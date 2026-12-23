package io.github.mayziran.chooseupdate.xposed

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import io.github.mayziran.chooseupdate.BuildConfig
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import org.json.JSONObject
import java.lang.reflect.Executable
import java.util.concurrent.ConcurrentHashMap

/**
 * Version-spoofing hider using the modern libxposed API (102).
 *
 * For every store process the module is scoped to, packages listed for that store report a huge
 * version code, so the store treats them as up to date. The config is read from the app's
 * read-only ContentProvider; a missing/broken config means "do nothing".
 *
 * Only version spoofing is used. List filtering for OPPO/Xiaomi was removed because a forced
 * stop makes their own update checks pick up the spoofed version.
 */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi")
class UpdateHider : XposedModule() {
    private val hookedStores = ConcurrentHashMap.newKeySet<String>()
    private var cachedContext: Context? = null
    private val readingConfig = ThreadLocal<Boolean>()

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        val store = param.packageName
        if (store !in SUPPORTED_STORES) return
        if (!hookedStores.add(store)) return
        // PackageLoadedParam.defaultClassLoader is API 29+. On API 28 the framework classes
        // being hooked are still reachable through the boot/system class loader.
        val classLoader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            param.defaultClassLoader
        } else {
            ClassLoader.getSystemClassLoader()
        }
        hookPackageManager(store, classLoader)
    }

    private fun hookPackageManager(store: String, classLoader: ClassLoader) {
        val manager = runCatching {
            Class.forName("android.app.ApplicationPackageManager", false, classLoader)
        }.getOrNull() ?: return

        val intClass = Int::class.javaPrimitiveType ?: return
        hookExecutable(
            runCatching { manager.getDeclaredMethod("getPackageInfo", String::class.java, intClass) }.getOrNull(),
            packageInfoHook(store),
        )
        hookExecutable(
            runCatching { manager.getDeclaredMethod("getInstalledPackages", intClass) }.getOrNull(),
            installedPackagesHook(store),
        )

        // API 33+ flags overloads. Resolved reflectively so older runtimes stay safe.
        val flagsClass = runCatching {
            Class.forName("android.content.pm.PackageManager\$PackageInfoFlags", false, classLoader)
        }.getOrNull()
        if (flagsClass != null) {
            hookExecutable(
                runCatching {
                    manager.getDeclaredMethod("getPackageInfo", String::class.java, flagsClass)
                }.getOrNull(),
                packageInfoHook(store),
            )
            hookExecutable(
                runCatching { manager.getDeclaredMethod("getInstalledPackages", flagsClass) }.getOrNull(),
                installedPackagesHook(store),
            )
        }

        hookExecutable(
            runCatching { PackageInfo::class.java.getDeclaredMethod("getLongVersionCode") }.getOrNull(),
            object : XposedInterface.Hooker {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val info = chain.thisObject as? PackageInfo
                    if (info != null && isHidden(store, info.packageName)) {
                        return SPOOF_VERSION_CODE
                    }
                    return chain.proceed()
                }
            },
        )
    }

    private fun packageInfoHook(store: String): XposedInterface.Hooker =
        object : XposedInterface.Hooker {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                val packageName = chain.getArg(0) as? String
                val result = chain.proceed()
                val info = result as? PackageInfo
                if (packageName != null && info != null && isHidden(store, packageName)) {
                    spoil(info)
                }
                return result
            }
        }

    private fun installedPackagesHook(store: String): XposedInterface.Hooker =
        object : XposedInterface.Hooker {
            override fun intercept(chain: XposedInterface.Chain): Any? {
                val result = chain.proceed()
                val packages = result as? List<*> ?: return result
                for (item in packages) {
                    val info = item as? PackageInfo ?: continue
                    if (isHidden(store, info.packageName)) spoil(info)
                }
                return result
            }
        }

    private fun hookExecutable(executable: Executable?, hooker: XposedInterface.Hooker) {
        if (executable == null) return
        runCatching {
            hook(executable).intercept(hooker)
        }.onFailure {
            log(android.util.Log.ERROR, TAG, "hook failed: ${executable.name}: ${it.message}")
        }
    }

    private fun spoil(info: PackageInfo) {
        info.versionCode = Int.MAX_VALUE
        info.longVersionCode = SPOOF_VERSION_CODE
    }

    private fun isHidden(store: String, packageName: String): Boolean {
        if (readingConfig.get() == true) return false
        val context = targetContext() ?: return false
        readingConfig.set(true)
        val config = try {
            ConfigCache.get(context)
        } finally {
            readingConfig.set(false)
        }
        val hidden = if (store == PLAY_STORE) {
            config.hiddenFromPlay
        } else if (store in config.domesticPackages) {
            config.hiddenFromDomestic
        } else {
            emptySet()
        }
        return packageName in hidden
    }

    private fun targetContext(): Context? {
        cachedContext?.let { return it }
        val context = runCatching {
            val activityThread = Class.forName("android.app.ActivityThread")
            val method = activityThread.getDeclaredMethod("currentApplication")
            method.isAccessible = true
            method.invoke(null) as? Application
        }.getOrNull()
        if (context != null) cachedContext = context
        return context
    }

    private data class ConfigSnapshot(
        val hiddenFromPlay: Set<String> = emptySet(),
        val hiddenFromDomestic: Set<String> = emptySet(),
        val domesticPackages: Set<String> = emptySet(),
    )

    private object ConfigCache {
        private const val TTL_MS = 1_000L
        private var snapshot = ConfigSnapshot()
        private var loadedAt = 0L

        @Synchronized
        fun get(context: Context): ConfigSnapshot {
            val now = SystemClock.elapsedRealtime()
            if (now - loadedAt < TTL_MS) return snapshot
            val parsed = query(context)
            if (parsed != null) snapshot = parsed
            loadedAt = now
            return snapshot
        }

        private fun query(context: Context): ConfigSnapshot? = runCatching {
            val cursor = context.contentResolver.query(
                Uri.parse("content://$AUTHORITY/module"),
                null,
                null,
                null,
                null,
            ) ?: return null
            cursor.use {
                if (!it.moveToFirst()) return null
                val json = it.getString(0) ?: return null
                parse(JSONObject(json))
            }
        }.onFailure {
            android.util.Log.e(TAG, "config read failed: ${it.message}")
        }.getOrNull()

        private fun parse(json: JSONObject): ConfigSnapshot {
            val domestic = mutableSetOf<String>()
            json.optJSONArray("domesticPackages")?.let { array ->
                for (index in 0 until array.length()) {
                    array.optString(index).takeIf { it.isNotBlank() }?.let(domestic::add)
                }
            }
            return ConfigSnapshot(
                hiddenFromPlay = readSet(json, "hiddenFromPlay"),
                hiddenFromDomestic = readSet(json, "hiddenFromDomestic"),
                domesticPackages = domestic,
            )
        }

        private fun readSet(json: JSONObject, key: String): Set<String> {
            val array = json.optJSONArray(key) ?: return emptySet()
            val result = mutableSetOf<String>()
            for (index in 0 until array.length()) {
                array.optString(index).takeIf { it.isNotBlank() }?.let(result::add)
            }
            return result
        }
    }

    private companion object {
        const val TAG = "ChooseUpdate"
        val AUTHORITY = BuildConfig.APPLICATION_ID + ".config"
        const val PLAY_STORE = "com.android.vending"
        const val SPOOF_VERSION_CODE = Int.MAX_VALUE.toLong()
        val SUPPORTED_STORES = setOf(
            PLAY_STORE,
            "com.heytap.market",
            "com.oppo.market",
            "com.xiaomi.market",
        )
    }
}
