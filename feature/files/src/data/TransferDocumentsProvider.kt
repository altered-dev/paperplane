package tv.airplay.transfer.android

import android.database.Cursor
import android.database.MatrixCursor
import android.os.Build
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Path
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException

class TransferDocumentsProvider : DocumentsProvider() {
    private val app get() = requireNotNull(context)
    private val folder = "received"
    private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_FLAGS)

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val roots = MatrixCursor(projection ?: arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID,
            Root.COLUMN_TITLE, Root.COLUMN_FLAGS, Root.COLUMN_ICON))
        roots.newRow().apply {
            add(Root.COLUMN_ROOT_ID, folder)
            add(Root.COLUMN_DOCUMENT_ID, folder)
            add(Root.COLUMN_TITLE, "Paperplane")
            add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY)
            add(Root.COLUMN_ICON, app.applicationInfo.icon)
        }
        return roots
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val result = MatrixCursor(projection ?: columns)
        if (documentId == folder) {
            result.document(folder, "Paperplane", Document.MIME_TYPE_DIR, null)
        } else {
            list(result, documentId)
            if (result.count == 0) throw FileNotFoundException()
        }
        return result
    }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor {
        if (parentDocumentId != folder) throw FileNotFoundException()
        return MatrixCursor(projection ?: columns).also { list(it, null) }
    }

    override fun findDocumentPath(parentDocumentId: String?, childDocumentId: String): Path {
        if (childDocumentId != folder && !isChildDocument(folder, childDocumentId)) throw FileNotFoundException()
        val ids = when (parentDocumentId) {
            childDocumentId -> listOf(childDocumentId)
            null, folder -> if (childDocumentId == folder) listOf(folder) else listOf(folder, childDocumentId)
            else -> throw FileNotFoundException()
        }
        return Path(if (parentDocumentId == null) folder else null, ids)
    }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean {
        if (parentDocumentId != folder || documentId == folder) return false
        return try { queryDocument(documentId, arrayOf(Document.COLUMN_DOCUMENT_ID)).use { it.moveToFirst() } }
        catch (_: FileNotFoundException) { false }
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (mode != "r" || !isChildDocument(folder, documentId)) throw FileNotFoundException()
        if (Build.VERSION.SDK_INT >= 29) {
            val uri = android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, documentId.toLong())
            return app.contentResolver.openFileDescriptor(uri, "r", signal) ?: throw FileNotFoundException()
        }
        return ParcelFileDescriptor.open(File(legacyDir(), documentId.removePrefix("legacy-")), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    @Suppress("DEPRECATION")
    private fun legacyDir() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Paperplane")

    private fun list(result: MatrixCursor, filter: String?) {
        if (Build.VERSION.SDK_INT < 29) {
            for (file in legacyDir().listFiles().orEmpty()) {
                if (!file.isFile || file.isHidden || file.canonicalFile.parentFile != legacyDir().canonicalFile) continue
                val id = "legacy-" + file.name
                if (filter != null && filter != id) continue
                val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
                result.document(id, file.name, type ?: "application/octet-stream", file.length())
            }
            return
        }
        val fields = arrayOf("_id", "_display_name", "mime_type", "_size")
        val conditions = mutableListOf("relative_path=?", "is_pending=0")
        val arguments = mutableListOf("Download/Paperplane/")
        if (Build.VERSION.SDK_INT >= 30) {
            conditions.add("owner_package_name=?")
            arguments.add(app.packageName)
        }
        if (filter != null) {
            conditions.add("_id=?")
            arguments.add(filter.toLongOrNull()?.toString() ?: return)
        }
        app.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, fields,
            conditions.joinToString(" AND "), arguments.toTypedArray(), "_display_name ASC")?.use { cursor ->
            while (cursor.moveToNext()) result.document(cursor.getLong(0).toString(), cursor.getString(1),
                cursor.getString(2) ?: "application/octet-stream", cursor.getLong(3))
        }
    }

    private fun MatrixCursor.document(id: String, name: String, mime: String, size: Long?) {
        newRow().apply {
            add(Document.COLUMN_DOCUMENT_ID, id)
            add(Document.COLUMN_DISPLAY_NAME, name)
            add(Document.COLUMN_MIME_TYPE, mime)
            add(Document.COLUMN_SIZE, size)
            add(Document.COLUMN_FLAGS, 0)
        }
    }
}
