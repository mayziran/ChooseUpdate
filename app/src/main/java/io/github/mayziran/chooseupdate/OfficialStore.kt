package io.github.mayziran.chooseupdate

import android.content.Context

enum class OfficialStore(
    val prefValue: String,
    val label: String,
    val shortLabel: String,
    val storePackages: List<String>,
) {
    OPPO(
        "oppo",
        "OPPO 软件商店",
        "OPPO",
        listOf("com.heytap.market", "com.oppo.market"),
    ),
    XIAOMI(
        "xiaomi",
        "小米应用商店",
        "小米",
        listOf("com.xiaomi.market"),
    ),
    ;

    companion object {
        fun fromPref(value: String?): OfficialStore? =
            entries.firstOrNull { it.prefValue == value }

        fun detect(context: Context): OfficialStore {
            val hasOppo = OPPO.storePackages.any { context.isInstalled(it) }
            val hasXiaomi = XIAOMI.storePackages.any { context.isInstalled(it) }
            return if (hasXiaomi && !hasOppo) XIAOMI else OPPO
        }

        fun labelForInstaller(installer: String): String = when (installer) {
            "" -> "未知"
            "com.android.vending" -> "Play"
            "com.heytap.market", "com.oppo.market" -> "OPPO"
            "com.xiaomi.market" -> "小米"
            else -> installer
        }
    }
}

private fun Context.isInstalled(packageName: String): Boolean =
    runCatching { packageManager.getPackageInfo(packageName, 0) }.isSuccess
