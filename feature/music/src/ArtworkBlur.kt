package tv.airplay.music

import android.graphics.Bitmap
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

internal suspend fun blurArtwork(bitmap: Bitmap): Bitmap {
    val scale = (320f / maxOf(bitmap.width, bitmap.height)).coerceAtMost(1f)
    val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
    val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
    val small = Bitmap.createScaledBitmap(bitmap, width, height, true)
    val pixels = IntArray(width * height)
    val intermediate = IntArray(pixels.size)
    small.getPixels(pixels, 0, width, 0, 0, width, height)
    if (small !== bitmap) small.recycle()
    // Three separable box passes approximate a Gaussian without requiring RenderEffect on Android 11.
    repeat(3) {
        coroutineContext.ensureActive()
        blurLines(pixels, intermediate, width, height, 1, width)
        coroutineContext.ensureActive()
        blurLines(intermediate, pixels, height, width, width, 1)
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

private fun blurLines(input: IntArray, output: IntArray, length: Int, lines: Int, step: Int, stride: Int) {
    val radius = 14
    val samples = radius * 2 + 1
    for (line in 0 until lines) {
        val offset = line * stride
        fun colorAt(index: Int) = input[offset + index.coerceIn(0, length - 1) * step]
        var red = 0
        var green = 0
        var blue = 0
        for (index in -radius..radius) {
            val color = colorAt(index)
            red += color shr 16 and 255
            green += color shr 8 and 255
            blue += color and 255
        }
        for (index in 0 until length) {
            output[offset + index * step] = (255 shl 24) or
                ((red / samples) shl 16) or ((green / samples) shl 8) or (blue / samples)
            val added = colorAt(index + radius + 1)
            val removed = colorAt(index - radius)
            red += (added shr 16 and 255) - (removed shr 16 and 255)
            green += (added shr 8 and 255) - (removed shr 8 and 255)
            blue += (added and 255) - (removed and 255)
        }
    }
}
