/*
 * Xiaomi protocol implementation based on AppMarket.
 */
package io.github.mayziran.chooseupdate

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

object XiaomiClient {
    private const val UPDATE = "https://updateinfo.market.xiaomi.com/apm/updateinfo/v2?lo=CN"
    private const val SALT = "good luck!"
    private const val TABLE = "leDTKhmg4MafVFp73x6djvLiHn2G9XPruARBwS0q1OzNJt8WobZsQcYyEICk5U-_"
    private const val USER_AGENT =
        "Dalvik/2.1.0 (Linux; U; Android 16; 2509FPN0BC Build/BP2A.250605.031.A3)"
    private const val BATCH_SIZE = 100
    private const val HEX = "0123456789ABCDEF"
    private const val USE_EXP_ID =
        "2023001,2311551,2398789,2398846,2346056,2075312,2362289,2378691,2403435,2263575," +
            "2404589,2333160,2286434,1411227,1978999,2368587,2362073,2059056"

    private val SIGNED_KEYS = setOf(
        "activedTimeInterval", "ad", "adExchangeFlag", "adFlag", "apkChannel", "appId",
        "bottomTab", "carrier", "clientId", "co", "count", "cpuArchitecture", "device",
        "deviceType", "digestParams", "downloadingAppInfo", "excludedAppIds", "ext_apkChannel",
        "ext_marketType", "flag", "folderName", "get", "gpId", "h5", "id", "imei",
        "installDay", "installError", "instance_id", "international", "keyword", "la",
        "launchDay", "lo", "marketVersion", "miuiBigVersionCode", "miuiBigVersionName",
        "model", "_n", "needLruCache", "network", "newUser", "oldApkHash", "oldVersionCode",
        "os", "packageName", "packageNameList", "page", "pageConfigVersion", "pageRef",
        "pageSize", "pageTag", "params", "pos", "posChain", "previousAppIds",
        "proxyTimeout", "query", "reason", "recentInstallCompleteAppInfo", "ref",
        "refPosition", "refresh", "refs", "resolution", "ro", "sco", "sdk", "searchScope",
        "shouldNativeInterceptRequest", "sid", "sla", "sourcePackage", "stamp",
        "targetVersionCode", "type", "update", "versionCode", "webResVersion", "zoneSuffix",
        "aiQuery",
    )

    @SuppressLint("HardwareIds")
    fun check(context: Context, apps: List<InstalledApp>): List<StoreApp> {
        if (apps.isEmpty()) return emptyList()
        val androidId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID,
        ) ?: "chooseupdate"
        val instanceId = hex(sha256("chooseupdate-xiaomi:$androidId")).take(32)
        return check(apps, instanceId)
    }

    internal fun check(apps: List<InstalledApp>, instanceId: String): List<StoreApp> {
        val merged = LinkedHashMap<String, StoreApp>()
        for (chunk in apps.chunked(BATCH_SIZE)) {
            val fields = fields(chunk, instanceId)
            signForm(fields)
            parse(post(query(fields)), merged)
        }
        return merged.values.toList()
    }

    private fun fields(apps: List<InstalledApp>, instanceId: String): LinkedHashMap<String, String> {
        val zeros = List(apps.size) { "0" }.joinToString(",")
        val packages = apps.joinToString(",") { it.packageName }
        return LinkedHashMap<String, String>().apply {
            put("activedTimeInterval", "1")
            put("co", "CN")
            put("cpuArchitecture", "arm64-v8a")
            put("device", "popsicle")
            put("deviceType", "0")
            put("installDay", "1")
            put("instance_id", instanceId)
            put("la", "zh")
            put("launchDay", "1")
            put("lo", "CN")
            put("marketVersion", "40007460")
            put("miuiBigVersionCode", "816")
            put("miuiBigVersionName", "V816")
            put("model", "2509FPN0BC")
            put("network", "unknown")
            put("newUser", "false")
            put("os", "OS3.0.315.0.WPBCNXM")
            put("osV2", "OS3.0.315.0.WPBCNXM")
            put("osBigVersionCode", "3")
            put("osBigVersionName", "OS3.0")
            put("androidVersion", "16")
            put("pageConfigVersion", "18432101")
            put("resolution", "1200*2608")
            put("densityDpi", "480")
            put("densityScaleFactor", "3.0")
            put("hybridFrameworkVersion", "13170201")
            put("supportedIslandVersion", "3")
            put("hasGMSCore", "true")
            put("ro", "unknown")
            put("sdk", "36")
            put("webResVersion", "3193")
            put("oaId", "6f24320b1e9596bf")
            put("ARCoreApkVersion", "-1")
            put("childMode", "0")
            put("clientConfigVersion", "447")
            put("clientFlag", "2")
            put("debugMode", "false")
            put("downloadRestriction", "1")
            put("downloadRestrictionMode", "0")
            put("isMiuiLite", "false")
            put("isSupportIsland", "true")
            put("isSupportMessageBox", "true")
            put("isSupportQuickGameInstall", "true")
            put("isSupportUninstall", "true")
            put("isTangoEnabled", "true")
            put("minorsMode", "false")
            put("needBlockWelfare", "true")
            put("privacyCompliance", "true")
            put("rankTypeV2", "true")
            put("rustRuntimeVersion", "1.6.0")
            put("supportAgent", "true")
            put("supportBundle", "1")
            put("supportDownloaderUpdate", "1")
            put("supportOperateIcon", "true")
            put("supportPatchVer", "0,1,2,3")
            put("supportSmallApk", "true")
            put("useExpId", USE_EXP_ID)
            put("apkSource", zeros)
            put("autoUpdateEnabled", "false")
            put("background", "false")
            put("invalidSystemPackageHash", "null")
            put("session_id", instanceId + System.currentTimeMillis())
            put("showUnfitnessApp", "true")
            put("splits", zeros)
            put("packageName", packages)
            // The update endpoint only returns apps that have a newer version. Reporting 0
            // asks "does the store know this package" and also yields the store version.
            put("versionCode", List(apps.size) { "0" }.joinToString(","))
            put("oldApkHash", zeros)
            put("installedByMarket", zeros)
            put("ref", "update")
        }
    }

    private fun signForm(fields: MutableMap<String, String>) {
        val nonce = "${System.currentTimeMillis()}_${Random.nextInt(1000)}"
        val separator = if (UPDATE.contains("?")) "&" else "?"
        val signatureUrl = if (fields.isEmpty()) UPDATE else UPDATE + separator + query(fields)
        fields["_n"] = nonce
        fields["_s"] = signature(signatureUrl, nonce)
        fields["_v"] = "1"
    }

    private fun signature(url: String, nonce: String): String {
        val timestamp = nonce.substringBefore('_').toLong()
        val arranged = arrange(urlDecode(url), nonce)
        val algorithm = when ((timestamp % 4).toInt()) {
            0 -> "HmacMD5"
            1 -> "HmacSHA256"
            2 -> "HmacSHA1"
            else -> "HmacSHA384"
        }
        val mac = Mac.getInstance(algorithm)
        mac.init(SecretKeySpec((SALT + nonce).toByteArray(), algorithm))
        return xiaomiBase64(mac.doFinal(arranged.toByteArray()))
    }

    private fun arrange(decodedUrl: String, nonce: String): String {
        val queryStart = decodedUrl.indexOf('?')
        val urlPart = if (queryStart >= 0) decodedUrl.substring(0, queryStart) else decodedUrl
        val paramsText = if (queryStart >= 0 && queryStart + 1 < decodedUrl.length) {
            decodedUrl.substring(queryStart + 1)
        } else {
            ""
        }
        var slashCount = 0
        var reversingHost = true
        val builder = StringBuilder()
        for (ch in urlPart) {
            if (ch == '/' && reversingHost) {
                slashCount++
                if (slashCount == 3) {
                    builder.append('\n').append(ch)
                    reversingHost = false
                } else {
                    builder.insert(0, ch)
                }
            } else if (reversingHost) {
                builder.insert(0, ch)
            } else {
                builder.append(ch)
            }
        }
        builder.append('\n')

        val params = paramsText.split('&')
            .filter { it.isNotEmpty() && !it.startsWith("_n=") && !it.startsWith("_s=") && !it.startsWith("_v=") }
            .toMutableList()
        params.add("_n=$nonce")
        val plist = StringBuilder()
        params.forEachIndexed { index, param ->
            val key = param.substringBefore('=')
            if (SIGNED_KEYS.contains(key)) {
                plist.append(key)
                if (index != params.lastIndex) plist.append(';')
            }
        }
        params.add("_p=$plist")
        params.sortWith(String.CASE_INSENSITIVE_ORDER)

        for ((index, param) in params.withIndex()) {
            val key = param.substringBefore('=')
            val signed = if (param.contains('=')) SIGNED_KEYS.contains(key) else true
            if (!signed) {
                if (index == params.lastIndex && builder.endsWith("=")) {
                    builder.deleteCharAt(builder.lastIndex)
                }
                continue
            }
            val segments = param.split('=')
            builder.append(segments.first())
            for (i in 1 until segments.size) {
                builder.append('&').append(segments[i].reversedChars())
            }
            if (index != params.lastIndex) builder.append('=')
        }
        val lineFeed = builder.indexOf("\n")
        return builder.substring(lineFeed + 1)
    }

    private fun String.reversedChars(): String {
        val out = CharArray(length)
        for (index in indices) out[length - 1 - index] = this[index]
        return out.concatToString()
    }

    private fun xiaomiBase64(bytes: ByteArray): String {
        val out = StringBuilder()
        var i = 0
        while (i + 2 < bytes.size) {
            val b1 = bytes[i].toInt() and 0xff
            val b2 = bytes[i + 1].toInt() and 0xff
            val b3 = bytes[i + 2].toInt() and 0xff
            out.append(TABLE[(b1 shr 2) and 0x3f])
            out.append(TABLE[((b1 shl 4) or (b2 shr 4)) and 0x3f])
            out.append(TABLE[((b2 shl 2) or (b3 shr 6)) and 0x3f])
            out.append(TABLE[b3 and 0x3f])
            i += 3
        }
        val remaining = bytes.size - i
        if (remaining == 1) {
            val b1 = bytes[i].toInt() and 0xff
            out.append(TABLE[(b1 shr 2) and 0x3f])
            out.append(TABLE[(b1 shl 4) and 0x3f])
        } else if (remaining == 2) {
            val b1 = bytes[i].toInt() and 0xff
            val b2 = bytes[i + 1].toInt() and 0xff
            out.append(TABLE[(b1 shr 2) and 0x3f])
            out.append(TABLE[((b1 shl 4) or (b2 shr 4)) and 0x3f])
            out.append(TABLE[(b2 shl 2) and 0x3f])
        }
        return out.toString()
    }

    private fun enc(value: String): String {
        val out = StringBuilder()
        for (byte in value.toByteArray()) {
            val code = byte.toInt() and 0xff
            when {
                code in 'a'.code..'z'.code ||
                    code in 'A'.code..'Z'.code ||
                    code in '0'.code..'9'.code ||
                    code == '-'.code || code == '.'.code ||
                    code == '_'.code || code == '~'.code -> out.append(code.toChar())

                else -> out.append('%')
                    .append(HEX[code ushr 4])
                    .append(HEX[code and 0x0f])
            }
        }
        return out.toString()
    }

    private fun query(params: Map<String, String>): String =
        params.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }

    private fun urlDecode(url: String): String = URLDecoder.decode(url, "UTF-8")

    private fun post(body: String): String {
        val connection = URL(UPDATE).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.doOutput = true
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.use { it.readBytes() } ?: ByteArray(0)
            if (code !in 200..299) {
                throw IllegalStateException("Xiaomi HTTP $code: ${raw.decodeToString().take(300)}")
            }
            return raw.decodeToString()
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(jsonText: String, merged: MutableMap<String, StoreApp>) {
        val json = JSONObject(jsonText)
        fun addArray(name: String) {
            val array = json.optJSONArray(name) ?: return
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val packageName = item.optString("packageName").trim()
                if (packageName.isEmpty()) continue
                val versionCode = item.optLong("versionCode", 0L)
                val versionName = item.optString("versionName").trim()
                val displayName = item.optString("displayName").trim().ifEmpty { packageName }
                val previous = merged[packageName]
                if (previous == null || versionCode > previous.versionCode) {
                    merged[packageName] = StoreApp(packageName, displayName, versionName, versionCode)
                }
            }
        }
        addArray("listApp")
        addArray("miuiApp")
        val support = json.optJSONArray("support64Pkgs")
        if (support != null) {
            for (index in 0 until support.length()) {
                val packageName = support.optString(index).trim()
                if (packageName.isNotEmpty() && !merged.containsKey(packageName)) {
                    merged[packageName] = StoreApp(packageName, packageName, "", 0L)
                }
            }
        }
    }

    private fun sha256(value: String): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray())

    private fun hex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0f])
        }
        return out.toString()
    }
}
