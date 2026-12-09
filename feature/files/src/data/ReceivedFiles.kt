package tv.airplay.transfer.android

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

internal class ReceivedFiles @Inject constructor(@ApplicationContext private val context: Context) {
    private val authority = context.packageName + ".files"

    fun folderIntent(): Intent? {
        val tree = DocumentsContract.buildTreeDocumentUri(authority, "received")
        val document = DocumentsContract.buildDocumentUriUsingTree(tree, "received")
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(document, Document.MIME_TYPE_DIR)
            clipData = ClipData.newRawUri("Paperplane", tree)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        }
        val packages = context.packageManager
        if (view.resolveActivity(packages) != null) return view

        val browse = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(DocumentsContract.EXTRA_INITIAL_URI, document)
            clipData = ClipData.newRawUri("Paperplane", tree)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        }
        return browse.takeIf { it.resolveActivity(packages) != null }
    }

    fun fileIntent(source: String): Intent {
        val original = Uri.parse(source)
        val uri = if (original.scheme == "file") {
            val name = requireNotNull(original.lastPathSegment)
            DocumentsContract.buildDocumentUri(authority, "legacy-" + name)
        } else {
            require(original.scheme == "content")
            original
        }
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, context.contentResolver.getType(uri) ?: "application/octet-stream")
            clipData = ClipData.newRawUri("Paperplane", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
