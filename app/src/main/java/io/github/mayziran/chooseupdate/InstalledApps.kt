package io.github.mayziran.chooseupdate

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build

data class InstalledApp(
    val packageName: String,
    val label: String,
    val versionName: String,
    val isSystem: Boolean,
    val targetSdk: Int,
    val installer: String,
    val firstInstallTime: Long,
    val lastUpdateTime: Long,
)

object InstalledApps {
    fun load(context: Context, includeSystem: Boolean = false): List<InstalledApp> {
        val pm = context.packageManager
        // Only package identity and the installer are needed; asking for signatures or
        // metadata makes this noticeably slower on Android 13+ without adding anything.
        val packages = pm.getInstalledPackages(0)
        val result = ArrayList<InstalledApp>(packages.size)
        for (info in packages) {
            val appInfo = info.applicationInfo ?: continue
            if (info.packageName == context.packageName) continue
            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                .getOrDefault(info.packageName)
            val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    pm.getInstallSourceInfo(info.packageName).installingPackageName.orEmpty()
                } catch (_: Exception) {
                    ""
                }
            } else {
                @Suppress("DEPRECATION")
                try {
                    pm.getInstallerPackageName(info.packageName).orEmpty()
                } catch (_: Exception) {
                    ""
                }
            }
            result += InstalledApp(
                packageName = info.packageName,
                label = label,
                versionName = info.versionName.orEmpty(),
                isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                targetSdk = appInfo.targetSdkVersion,
                installer = installer,
                firstInstallTime = info.firstInstallTime,
                lastUpdateTime = info.lastUpdateTime,
            )
        }
        val sorted = result.sortedBy { it.label.lowercase() }
        return if (includeSystem) sorted else sorted.filterNot { it.isSystem }
    }
}
