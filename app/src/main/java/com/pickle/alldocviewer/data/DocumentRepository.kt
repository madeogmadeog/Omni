package com.pickle.alldocviewer.data

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.pickle.alldocviewer.core.ByteSource
import com.pickle.alldocviewer.core.DocumentException
import com.pickle.alldocviewer.core.Html
import java.io.File

data class OpenedFile(
    val source: ByteSource,
    val name: String,
    val size: Long
)

/** Reads a document from a content/file Uri into memory and caches PDFs for rendering. */
class DocumentRepository(private val context: Context) {

    private val resolver: ContentResolver get() = context.contentResolver

    fun displayName(uri: Uri, fallback: String? = null): String {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            uri.lastPathSegment?.let { return it }
        }
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) {
                        val name = cursor.getString(index)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (e: Exception) {
            // Fall through to the fallback name.
        }
        return fallback?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "문서"
    }

    fun sizeOf(uri: Uri): Long {
        try {
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (index >= 0 && !cursor.isNull(index)) return cursor.getLong(index)
                }
            }
        } catch (e: Exception) {
            // Unknown size.
        }
        return 0L
    }

    fun rememberPermission(uri: Uri, flags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION) {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return
        try {
            resolver.takePersistableUriPermission(uri, flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: SecurityException) {
            // The provider did not offer a persistable grant; the transient one is still usable.
        }
    }

    fun open(uri: Uri, displayName: String? = null, takePermission: Boolean = true): OpenedFile {
        if (takePermission) rememberPermission(uri)
        val name = displayName(uri, displayName)
        val declaredSize = sizeOf(uri)
        if (declaredSize > ByteSource.MAX_ENTRY_BYTES) {
            throw DocumentException("파일이 너무 큽니다 (${Html.formatBytes(declaredSize)}). 96MB 이하 문서만 열 수 있습니다.")
        }
        val stream = try {
            when (uri.scheme) {
                ContentResolver.SCHEME_FILE -> uri.path?.let { File(it).inputStream() }
                else -> resolver.openInputStream(uri)
            }
        } catch (e: Exception) {
            null
        } ?: throw DocumentException("파일을 열 수 없습니다. 접근 권한이 만료되었을 수 있습니다.")

        val source = stream.use { input -> ByteSource.readStream(name, input) }
        return OpenedFile(source, name, declaredSize.takeIf { it > 0 } ?: source.size.toLong())
    }

    fun cachePdf(bytes: ByteArray): File {
        val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
        // Keep the cache small: remove files older than a day.
        val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        dir.listFiles()?.forEach { file -> if (file.lastModified() < cutoff) file.delete() }
        val file = File(dir, "doc-${System.currentTimeMillis()}-${bytes.size}.pdf")
        file.writeBytes(bytes)
        return file
    }
}
