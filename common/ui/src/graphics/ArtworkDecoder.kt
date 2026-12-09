package tv.airplay.ui.graphics

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.roundToInt

object ArtworkDecoder {
    fun decode(bytes: ByteArray, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while ((longest.toLong() + sample - 1) / sample > maxEdge * 2L) sample *= 2
        val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val edge = maxOf(image.width, image.height)
        if (edge <= maxEdge) return image
        val scale = maxEdge.toDouble() / edge
        return try {
            Bitmap.createScaledBitmap(image, (image.width * scale).roundToInt().coerceAtLeast(1),
                (image.height * scale).roundToInt().coerceAtLeast(1), true)
        } finally {
            image.recycle()
        }
    }
}
