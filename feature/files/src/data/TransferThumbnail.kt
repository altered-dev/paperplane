package tv.airplay.transfer.android

import android.graphics.BitmapFactory
import io.ktor.http.ContentType
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.contentType
import io.ktor.server.request.header
import io.ktor.server.request.receiveChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream

internal const val THUMBNAIL_BYTES = 32 * 1024
internal const val THUMBNAIL_EDGE = 192

internal suspend fun ApplicationCall.receiveThumbnail(
    transfers: FileTransferRuntime.BrowserTransfers,
    fileId: String,
) {
    transfers.beginThumbnail(fileId)
    try {
        requireTransfer(request.contentType().withoutParameters() == ContentType.Image.JPEG, 415, "thumbnail_type")
        val length = request.header("Content-Length")?.toLongOrNull()
        requireTransfer(length == null || length <= THUMBNAIL_BYTES, 413, "thumbnail_size")
        val channel = receiveChannel()
        val buffer = ByteArray(4096)
        val output = ByteArrayOutputStream(length?.toInt()?.coerceAtLeast(0) ?: 4096)
        withTimeout(15000) {
            while (true) {
                val count = channel.readAvailable(buffer, 0, buffer.size)
                if (count < 0) break
                requireTransfer(count <= THUMBNAIL_BYTES - output.size(), 413, "thumbnail_size")
                output.write(buffer, 0, count)
            }
        }
        val bytes = output.toByteArray()
        withContext(Dispatchers.Default) { validateJpeg(bytes) }
        transfers.attachThumbnail(fileId, bytes)
    } finally {
        transfers.endThumbnail()
    }
}

private fun validateJpeg(bytes: ByteArray) {
    requireTransfer(bytes.size >= 4 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() &&
        bytes[bytes.lastIndex - 1] == 0xff.toByte() && bytes.last() == 0xd9.toByte(), 400, "invalid_thumbnail")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    requireTransfer(bounds.outMimeType == "image/jpeg" && bounds.outWidth in 1..THUMBNAIL_EDGE &&
        bounds.outHeight in 1..THUMBNAIL_EDGE, 400, "thumbnail_dimensions")
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    requireTransfer(decoded != null, 400, "invalid_thumbnail")
    decoded?.recycle()
}
