package io.github.mayziran.chooseupdate

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupFile(
    val name: String,
    val uri: Uri,
    val modifiedAt: Long,
)

/**
 * Backup files live in a user-authorized SAF tree. The app only needs the tree URI; the
 * permission is persisted when the directory is selected.
 */
object ConfigBackup {
    private const val PREFIX = "ChooseUpdate-"
    private const val MIME = "application/json"

    fun create(context: Context, treeUri: Uri, config: UpdateConfig): String {
        val resolver = context.contentResolver
        val treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocumentId)
        val name = PREFIX + SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date()) + ".json"
        val document = DocumentsContract.createDocument(resolver, parent, MIME, name)
            ?: error("无法创建备份文件")
        try {
            resolver.openOutputStream(document, "wt")?.use { stream ->
                stream.write(config.toJson().toString(2).toByteArray(Charsets.UTF_8))
            } ?: error("无法写入备份文件")
        } catch (error: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, document) }
            throw error
        }
        return name
    }

    fun list(context: Context, treeUri: Uri): List<BackupFile> {
        val resolver = context.contentResolver
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val cursor = resolver.query(
            children,
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_LAST_MODIFIED,
            ),
            null,
            null,
            null,
        ) ?: return emptyList()
        val result = mutableListOf<BackupFile>()
        cursor.use {
            val idIndex = it.getColumnIndexOrThrow(Document.COLUMN_DOCUMENT_ID)
            val nameIndex = it.getColumnIndexOrThrow(Document.COLUMN_DISPLAY_NAME)
            val modifiedIndex = it.getColumnIndex(Document.COLUMN_LAST_MODIFIED)
            while (it.moveToNext()) {
                val name = it.getString(nameIndex) ?: continue
                if (!name.startsWith(PREFIX) || !name.endsWith(".json", ignoreCase = true)) continue
                val id = it.getString(idIndex) ?: continue
                result += BackupFile(
                    name = name,
                    uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id),
                    modifiedAt = if (modifiedIndex >= 0) it.getLong(modifiedIndex) else 0L,
                )
            }
        }
        return result.sortedWith(
            compareByDescending<BackupFile> { it.modifiedAt }
                .thenByDescending { it.name },
        )
    }

    fun read(context: Context, uri: Uri): String =
        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
            it.readText()
        } ?: error("无法读取备份文件")

    fun delete(context: Context, uri: Uri): Boolean =
        DocumentsContract.deleteDocument(context.contentResolver, uri)

    fun directoryName(context: Context, treeUri: Uri): String {
        val document = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri),
        )
        val cursor = context.contentResolver.query(
            document,
            arrayOf(Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )
        cursor?.use {
            if (it.moveToFirst()) {
                val index = it.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
                if (index >= 0) it.getString(index)?.takeIf(String::isNotBlank)?.let { name ->
                    return name
                }
            }
        }
        return treeUri.lastPathSegment ?: "已选择目录"
    }
}
