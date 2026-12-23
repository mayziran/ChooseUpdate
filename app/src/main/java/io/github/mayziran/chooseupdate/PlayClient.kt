package io.github.mayziran.chooseupdate

import android.content.Context
import com.aurora.gplayapi.NoopPlayLogger
import com.aurora.gplayapi.PlayClient as AuroraPlayClient
import com.aurora.gplayapi.android.NativeDeviceProperties
import com.aurora.gplayapi.device.DeviceProfile
import com.aurora.gplayapi.device.DeviceRegistry
import com.aurora.gplayapi.engine.OkHttpEngine
import com.aurora.gplayapi.model.AppField
import com.aurora.gplayapi.model.ItemFields
import com.aurora.gplayapi.session.DefaultPlaySessions
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit

data class PlayResult(
    val available: Boolean,
    val version: String,
)

data class PlayBatch(
    val results: Map<String, PlayResult>,
    val failures: Int,
    val failedPackages: Set<String> = emptySet(),
)

object PlayClient {
    private const val PACKAGES_PER_BATCH = 100
    private val FIELDS = ItemFields.of(AppField.VERSION)

    // gplayapi's full client, the same /fdfe/getItems lane Trove and Aurora Store use.
    // The anonymous session is minted once per region and then reused for every batch.
    @Volatile
    private var play: AuroraPlayClient? = null

    @Volatile
    private var playRegion: Locale? = null

    @Volatile
    private var realDeviceProfile: DeviceProfile? = null

    private fun client(region: Locale, context: Context): AuroraPlayClient {
        val current = play
        if (current != null && playRegion == region) return current
        synchronized(this) {
            val cached = play
            if (cached != null && playRegion == region) return cached
            val created = buildClient(region, context)
            play = created
            playRegion = region
            return created
        }
    }

    private fun buildClient(region: Locale, context: Context): AuroraPlayClient {
        val http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
        val engine = OkHttpEngine(http)
        val device = realDevice(context)
        val sessions = DefaultPlaySessions(
            engine,
            device,
            region,
            emptyList(),
            null,
            NoopPlayLogger,
        )
        return AuroraPlayClient(engine, sessions, NoopPlayLogger)
    }

    // Play uses the real device profile, the same source Trove reads on Android. Read it once:
    // NativeDeviceProperties enumerates every EGL config, and the profile must stay stable for
    // the anonymous session. Fall back only if the device cannot provide a complete profile.
    private fun realDevice(context: Context): DeviceProfile {
        realDeviceProfile?.let { return it }
        synchronized(this) {
            realDeviceProfile?.let { return it }
            val profile = runCatching {
                DeviceRegistry.parse(
                    "real-device",
                    NativeDeviceProperties.read(context.applicationContext),
                )
            }.getOrElse { DeviceRegistry.default }
            realDeviceProfile = profile
            return profile
        }
    }

    fun checkMany(
        packageNames: List<String>,
        region: Locale = Locale.US,
        context: Context,
        onProgress: ((Int) -> Unit)? = null,
    ): PlayBatch {
        val valid = packageNames.distinct().filter { PACKAGE_NAME.matches(it) }
        if (valid.isEmpty()) return PlayBatch(emptyMap(), 0)
        var play = client(region, context)

        val results = LinkedHashMap<String, PlayResult>()
        var failures = 0
        val failedPackages = LinkedHashSet<String>()
        var done = 0
        var resetAttempted = false
        runBlocking {
            for (chunk in valid.chunked(PACKAGES_PER_BATCH)) {
                val apps = try {
                    play.apps.details(chunk, FIELDS, emptyList())
                } catch (_: Exception) {
                    failures += chunk.size
                    failedPackages.addAll(chunk)
                    if (!resetAttempted) {
                        resetAttempted = true
                        // A stale anonymous session can fail every remaining batch.
                        // Rebuild once so later chunks get a fresh session.
                        synchronized(PlayClient) {
                            if (this@PlayClient.play === play) {
                                this@PlayClient.play = null
                                playRegion = null
                            }
                        }
                        play = runCatching { client(region, context) }.getOrElse { play }
                    }
                    emptyList()
                }
                for (app in apps) {
                    results[app.packageName] = PlayResult(
                        available = true,
                        version = app.versionName.ifBlank {
                            app.versionCode.takeIf { it > 0L }?.toString().orEmpty()
                        },
                    )
                }
                done += chunk.size
                onProgress?.invoke(done)
            }
        }
        return PlayBatch(results, failures, failedPackages)
    }

    private val PACKAGE_NAME = Regex("[A-Za-z0-9._]+")
}
