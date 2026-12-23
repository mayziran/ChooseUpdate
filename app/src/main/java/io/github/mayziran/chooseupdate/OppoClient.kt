/*
 * OPPO protocol implementation based on AppMarket.
 */
package io.github.mayziran.chooseupdate

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class StoreApp(
    val packageName: String,
    val displayName: String,
    val versionName: String,
    val versionCode: Long,
)

object OppoClient {
    private const val ACCEPT = "application/x2-protostuff; charset=UTF-8"
    private const val OAK = "cdb09c43063ea6bb"
    private const val SECOND_KEY = "09bdc58acb383220be08f4fe8a43775179"
    private const val OBSCURE =
        "STORENEWMIICeAIBADANBgkqhkiG9w0BAQEFAASCAmIwggJeAgEAAoGBANYFY/UJGSzhIhpx6YM5KJ9yRHc7YeURxzb9tDvJvMfENHlnP3DtVkOIjERbpsSd76fjtZnMWY60TpGLGyrNkvuV40L15JQhHAo9yURpPQoI0eg3SLFmTEI/MUiPRCwfwYf2deqKKlsmMSysYYHX9JiGzQuWiYZaawxprSuiqDGvAgMBAAECgYEAtQ0QV00gGABISljNMy5aeDBBTSBWG2OjxJhxLRbndZM81OsMFysgC7dq+bUS6ke1YrDWgsoFhRxxTtx/2gDYciGp/c/h0Td5pGw7T9W6zo2xWI5oh1WyTnn0Xj17O9CmOk4fFDpJ6bapL+fyDy7gkEUChJ9+p66WSAlsfUhJ2TECQQD5sFWMGE2IiEuz4fIPaDrNSTHeFQQr/ZpZ7VzB2tcG7GyZRx5YORbZmX1jR7l3H4F98MgqCGs88w6FKnCpxDK3AkEA225CphAcfyiH0ShlZxEXBgIYt3V8nQuc/g2KJtiV6eeFkxmOMHbVTPGkARvt5VoPYEjwPTg43oqTDJVtlWagyQJBAOvEeJLno9aHNExvznyD4/pR4hec6qqLNgMyIYMfHCl6d3UodVvC1HO1/nMPl+4GvuRnxuoBtxj/PTe7AlUbYPMCQQDOkf4sVv58tqslO+I6JNyHy3F5RCELtuMUR6rG5x46FLqqwGQbO8ORq+m5IZHTV/Uhr4h6GXNwDQRh1EpVW0gBAkAp/v3tPI1riz6UuG0I6uf5er26yl5evPyPrjrD299L4Qy/1EIunayC7JYcSGlR01+EDYYgwUkec+QgrRC/NstV"

    private const val HOST = "https://api-cn.store.heytapmobi.com"
    private const val PATH = "/update/global/v1/check"
    private const val CHANNEL = "4101"
    private const val CLIENT_VERSION_CODE = "122280"
    private const val CLIENT_VERSION_NAME = "12.22.80"
    private const val PACKAGE_VERSION = "38"
    private const val STAT_APP_CODE = "210"
    private const val REQUEST_CLASS = "com.heytap.cdo.global.update.domain.UpgradeReqV2"
    private const val HEX = "0123456789ABCDEF"
    private const val DETECT_VERSION_CODE = 0L
    private const val BATCH_SIZE = 100

    @SuppressLint("HardwareIds")
    fun check(context: Context, apps: List<InstalledApp>): List<StoreApp> {
        if (apps.isEmpty()) return emptyList()
        val seed = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID,
        ) ?: "chooseupdate"
        val merged = LinkedHashMap<String, StoreApp>()
        // The update endpoint only returns apps that have a newer version. Reporting 0 asks
        // "does the store know this package at all", which is what detection needs.
        for (chunk in apps.chunked(BATCH_SIZE)) {
            val response = post(
                encode(chunk),
                headers(System.currentTimeMillis(), seed),
            )
            parseStoreApps(response).forEach { app -> merged[app.packageName] = app }
        }
        return merged.values.toList()
    }

    internal fun headers(timestamp: Long, seed: String): Map<String, String> {
        val brand = "realme"
        val model = "RMX5062"
        val sdk = "36"
        val androidVersion = "16"
        val mobileRomVersion = "V16.1.0"
        val firmwareVersion = "16.0.8.301"
        val co = "CN"
        val base = listOf(brand, model, sdk, androidVersion, mobileRomVersion, STAT_APP_CODE)
            .joinToString("/")
        val userAgent = formUrlEncode("$base/$CHANNEL/$CLIENT_VERSION_CODE/$CLIENT_VERSION_NAME")
        val ocs = formUrlEncode("$base/${model}_${firmwareVersion}(CN01)/$CLIENT_VERSION_CODE")
        val openId = openId(seed)
        val sign = sign(ocs + timestamp + openId + PATH)
        val sg = secondarySign(
            (formUrlEncode(PATH) + ACCEPT + "post" + openId + timestamp).lowercase(),
            sign,
        )
        return linkedMapOf(
            "Accept" to ACCEPT,
            "Content-Type" to ACCEPT,
            "User-Agent" to userAgent,
            "oak" to OAK,
            "id" to openId,
            "ocs" to ocs,
            "appid" to "$brand#20171#$co",
            "appversion" to CLIENT_VERSION_NAME,
            "pkg-ver" to PACKAGE_VERSION,
            "romver" to PACKAGE_VERSION,
            "t" to timestamp.toString(),
            "sign" to sign,
            "sg" to sg,
            "user-region" to "CN",
            "system-locale" to "zh-CN",
            "supported-locales" to "zh-CN",
            "locale" to "zh-CN;CN",
        )
    }

    private fun openId(seed: String): String {
        fun derive(kind: String): String =
            hex(sha256("AppMarket/oppo-open-id/v1/$kind\u0000$seed".toByteArray())).lowercase()

        return "/${derive("guid")}/${derive("ouid")}/${derive("duid")}"
    }

    private fun sign(input: String): String {
        val key = (OAK + SECOND_KEY.substring(18, 34) + SECOND_KEY.substring(2, 18)).toByteArray()
        val out = ByteArrayOutputStream()
        out.write(key)
        out.write(input.toByteArray())
        out.write((input.length + 48).toString().toByteArray())
        out.write(OBSCURE.toByteArray())
        return hex(md5(out.toByteArray()))
    }

    private fun secondarySign(input: String, sign: String): String {
        val first = input + OAK + sign
        val firstDigest = md5((first + utf8Length(first)).toByteArray())
        val digit = firstDigest.sumOf { kotlin.math.abs(it.toInt()) % 10 } % 10
        val index = digit % SECONDARY_KEYS.size
        val second = input + SECONDARY_KEYS[index] + SECONDARY_SALTS[index]
        val digest = if (digit < 5) {
            md5((second + utf8Length(second)).toByteArray())
        } else {
            sha1((second + utf8Length(second)).toByteArray())
        }
        return hex(digest)
    }

    private fun utf8Length(value: String): Int = value.toByteArray().size

    private fun formUrlEncode(value: String): String {
        val out = StringBuilder(value.length)
        for (byte in value.toByteArray()) {
            val code = byte.toInt() and 0xff
            when {
                code == 0x20 -> out.append('+')
                code in 'a'.code..'z'.code ||
                    code in 'A'.code..'Z'.code ||
                    code in '0'.code..'9'.code ||
                    code == '-'.code || code == '.'.code ||
                    code == '*'.code || code == '_'.code -> out.append(code.toChar())

                else -> out.append('%')
                    .append(HEX[code ushr 4])
                    .append(HEX[code and 0x0f])
            }
        }
        return out.toString()
    }

    internal fun encode(apps: List<InstalledApp>): ByteArray {
        val messages = apps.map { app ->
            join(
                stringField(127, REQUEST_CLASS),
                stringField(1, app.packageName),
                longField(2, DETECT_VERSION_CODE),
                stringField(3, "0"),
                longField(4, 0L),
                longField(6, app.targetSdk.toLong()),
                stringField(10, ""),
                stringField(11, app.installer),
                longField(12, 0L),
                longField(13, 0L),
            )
        }
        return join(
            *messages.map { bytesField(1, it) }.toTypedArray(),
            longField(3, 0L),
            longField(5, 0L),
        )
    }

    private fun join(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach(out::write)
        return out.toByteArray()
    }

    private fun varint(value: Long): ByteArray {
        var remaining = value
        val out = ByteArrayOutputStream()
        while (true) {
            val byte = (remaining and 0x7f).toInt()
            remaining = remaining ushr 7
            if (remaining == 0L) {
                out.write(byte)
                break
            }
            out.write(byte or 0x80)
        }
        return out.toByteArray()
    }

    private fun key(number: Int, wireType: Int): ByteArray =
        varint((number.toLong() shl 3) or wireType.toLong())

    private fun longField(number: Int, value: Long): ByteArray = key(number, 0) + varint(value)

    private fun stringField(number: Int, value: String): ByteArray {
        val bytes = value.toByteArray()
        return key(number, 2) + varint(bytes.size.toLong()) + bytes
    }

    private fun bytesField(number: Int, value: ByteArray): ByteArray =
        key(number, 2) + varint(value.size.toLong()) + value

    internal fun post(body: ByteArray, headers: Map<String, String>): ByteArray {
        val connection = URL(HOST + PATH).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 40_000
            connection.doOutput = true
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.setRequestProperty("Accept-Encoding", "gzip")
            connection.setRequestProperty("Content-Encoding", "gzip")
            val gzipped = ByteArrayOutputStream().also { out ->
                GZIPOutputStream(out).use { it.write(body) }
            }.toByteArray()
            connection.outputStream.use { it.write(gzipped) }
            val code = connection.responseCode
            val raw = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.use { it.readBytes() } ?: ByteArray(0)
            val decoded = if (raw.size >= 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()) {
                GZIPInputStream(raw.inputStream()).use { it.readBytes() }
            } else {
                raw
            }
            if (code !in 200..299) {
                throw IllegalStateException("OPPO HTTP $code: ${decoded.decodeToString().take(300)}")
            }
            return decoded
        } finally {
            connection.disconnect()
        }
    }

    internal fun parseStoreApps(bytes: ByteArray): List<StoreApp> {
        val result = LinkedHashMap<String, StoreApp>()

        fun visit(message: ProtoMessage, depth: Int) {
            if (depth > 24) return
            val packageName = message.string(7)
            val versionCode = message.long(9)
            if (packageName.contains('.') && versionCode > 0L) {
                val displayName = message.string(3).ifBlank { packageName }
                val versionName = message.string(8)
                val previous = result[packageName]
                if (previous == null || versionCode > previous.versionCode) {
                    result[packageName] = StoreApp(packageName, displayName, versionName, versionCode)
                }
            }
            for (field in message.fields) {
                val raw = field.raw
                if (field.wireType == 2 && raw != null && raw.size > 1) {
                    val child = parseProto(raw)
                    if (child.fields.isNotEmpty()) visit(child, depth + 1)
                }
            }
        }

        visit(parseProto(bytes), 0)
        return result.values.toList()
    }

    private data class ProtoField(
        val number: Int,
        val wireType: Int,
        val raw: ByteArray?,
        val value: Long,
    )

    private class ProtoMessage(val fields: List<ProtoField>) {
        fun string(number: Int): String =
            fields.firstOrNull { it.number == number }?.raw?.decodeToString().orEmpty()

        fun long(number: Int): Long = fields.firstOrNull { it.number == number }?.value ?: 0L
    }

    private fun parseProto(bytes: ByteArray): ProtoMessage {
        val fields = ArrayList<ProtoField>()
        var offset = 0
        while (offset < bytes.size) {
            val key = readVarint(bytes, offset) ?: break
            offset = key.second
            val number = (key.first ushr 3).toInt()
            val wireType = (key.first and 7L).toInt()
            if (number <= 0) break
            when (wireType) {
                0 -> {
                    val value = readVarint(bytes, offset) ?: break
                    offset = value.second
                    fields += ProtoField(number, wireType, null, value.first)
                }

                1 -> {
                    if (offset + 8 > bytes.size) break
                    offset += 8
                    fields += ProtoField(number, wireType, null, 0L)
                }

                2 -> {
                    val length = readVarint(bytes, offset) ?: break
                    offset = length.second
                    if (length.first < 0L || length.first > bytes.size - offset) break
                    val end = offset + length.first.toInt()
                    fields += ProtoField(number, wireType, bytes.copyOfRange(offset, end), 0L)
                    offset = end
                }

                5 -> {
                    if (offset + 4 > bytes.size) break
                    offset += 4
                    fields += ProtoField(number, wireType, null, 0L)
                }

                else -> break
            }
        }
        return ProtoMessage(fields)
    }

    private fun readVarint(bytes: ByteArray, start: Int): Pair<Long, Int>? {
        var value = 0L
        var shift = 0
        var offset = start
        while (offset < bytes.size) {
            val byte = bytes[offset].toInt() and 0xff
            offset++
            value = value or ((byte and 0x7f).toLong() shl shift)
            if (byte and 0x80 == 0) return value to offset
            shift += 7
            if (shift > 63) return null
        }
        return null
    }

    private fun hex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (byte in bytes) {
            val value = byte.toInt() and 0xff
            out.append(HEX[value ushr 4]).append(HEX[value and 0x0f])
        }
        return out.toString()
    }

    private fun md5(bytes: ByteArray): ByteArray = MessageDigest.getInstance("MD5").digest(bytes)
    private fun sha1(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-1").digest(bytes)
    private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    private val SECONDARY_KEYS = arrayOf(
        "cab2f5d94d4eea71",
        "3e8d4f1ce5aa6e09",
        "c5ca81b0391663db",
        "517e95007dd031cb",
        "f8730121dba1cf23",
    )

    private val SECONDARY_SALTS = arrayOf(
        "d9275c219e852eb5e60cb5ceccd523b5",
        "6bf7d491e5ab9da2931f91eb4c9a1640",
        "0ca3e6b70c4e0fc4cf53ead33d158e83",
        "464c6045b59a38069a3e585d8bfe3b90",
        "f1184b1998cccddd10aa5b8dd039ef8f",
    )
}
