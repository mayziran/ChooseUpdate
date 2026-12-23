package io.github.mayziran.chooseupdate

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CachedApp(
    val packageName: String,
    val label: String,
    val installedVersion: String,
    val officialVersion: String,
    val playVersion: String,
    val installer: String,
    val system: Boolean,
    val firstInstallTime: Long = 0L,
    val lastUpdateTime: Long = 0L,
)

data class StoreCache(
    var timestamp: Long,
    var storeCount: Int,
    var scanned: MutableSet<String>,
    var apps: MutableList<CachedApp>,
)

object CacheStore {
    private const val VERSION = 1

    fun load(context: Context, store: String): StoreCache? {
        val file = file(context, store)
        if (!file.exists()) return null
        return try {
            val root = JSONObject(file.readText())
            if (root.optInt("version") != VERSION) return null
            val scanned = mutableSetOf<String>()
            root.optJSONArray("scanned")?.let { array ->
                for (index in 0 until array.length()) {
                    array.optString(index).takeIf { it.isNotBlank() }?.let(scanned::add)
                }
            }
            val apps = mutableListOf<CachedApp>()
            root.optJSONArray("apps")?.let { array ->
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val packageName = item.optString("packageName")
                    if (packageName.isBlank()) continue
                    apps += CachedApp(
                        packageName = packageName,
                        label = item.optString("label").ifBlank { packageName },
                        installedVersion = item.optString("installedVersion"),
                        officialVersion = item.optString("officialVersion"),
                        playVersion = item.optString("playVersion"),
                        installer = item.optString("installer"),
                        system = item.optBoolean("system"),
                        firstInstallTime = item.optLong("firstInstallTime"),
                        lastUpdateTime = item.optLong("lastUpdateTime"),
                    )
                }
            }
            StoreCache(
                timestamp = root.optLong("timestamp"),
                storeCount = root.optInt("storeCount"),
                scanned = scanned,
                apps = apps,
            )
        } catch (_: Exception) {
            null
        }
    }

    fun save(context: Context, store: String, cache: StoreCache) {
        val file = file(context, store)
        val root = JSONObject()
            .put("version", VERSION)
            .put("timestamp", cache.timestamp)
            .put("storeCount", cache.storeCount)
        root.put("scanned", JSONArray(cache.scanned.toList()))
        val apps = JSONArray()
        for (app in cache.apps) {
            apps.put(
                JSONObject()
                    .put("packageName", app.packageName)
                    .put("label", app.label)
                    .put("installedVersion", app.installedVersion)
                    .put("officialVersion", app.officialVersion)
                    .put("playVersion", app.playVersion)
                    .put("installer", app.installer)
                    .put("system", app.system)
                    .put("firstInstallTime", app.firstInstallTime)
                    .put("lastUpdateTime", app.lastUpdateTime),
            )
        }
        root.put("apps", apps)
        try {
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(root.toString())
            if (!temp.renameTo(file)) {
                file.writeText(root.toString())
                temp.delete()
            }
        } catch (_: Exception) {
            // Best effort; a failed write only costs a re-scan next time.
        }
    }

    private fun file(context: Context, store: String): File =
        File(context.filesDir, "cache_$store.json")
}
