package io.github.mayziran.chooseupdate

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Binder
import android.os.Process

class ModuleConfigProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val context = context ?: error("provider context unavailable")
        if (!isAllowedCaller(context)) {
            // The module only reads this from the supported store processes. Returning an
            // empty cursor keeps the config private without crashing the caller.
            return MatrixCursor(arrayOf("json"))
        }
        val cursor = MatrixCursor(arrayOf("json"))
        cursor.addRow(arrayOf(ConfigStore.toJson(context)))
        return cursor
    }

    override fun getType(uri: Uri): String =
        "vnd.android.cursor.item/vnd.${BuildConfig.APPLICATION_ID}.config"

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("read-only provider")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("read-only provider")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("read-only provider")

    private fun isAllowedCaller(context: android.content.Context): Boolean {
        val uid = Binder.getCallingUid()
        if (uid == Process.myUid()) return true
        val packages = runCatching {
            context.packageManager.getPackagesForUid(uid)
        }.getOrNull() ?: return false
        return packages.any { it in ALLOWED_CALLERS }
    }

    private companion object {
        val ALLOWED_CALLERS = setOf(
            "com.android.vending",
            "com.heytap.market",
            "com.oppo.market",
            "com.xiaomi.market",
        )
    }
}
