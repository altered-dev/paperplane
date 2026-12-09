package tv.airplay.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Builds one short loop of the stippled backdrop on the worker, then reuses its frames. */
internal class BackdropGrid(private val bounds: IntSize, private val density: Float) {
    class Frame(val bounds: IntSize, val mask: Bitmap)

    private data class Dot(
        val x: Float, val y: Float, val weight: Float,
        val sinA: Float, val cosA: Float, val sinB: Float, val cosB: Float, val sinC: Float, val cosC: Float,
    )

    private val step = 14 * density
    private val columns = ceil(bounds.width / step).toInt()
    private val dots = List(columns * ceil(bounds.height / step).toInt()) { index ->
        val x = (index % columns) * step
        val y = (index / columns) * step
        val px = x / bounds.width
        val py = y / bounds.height
        val random = sin(x / density * .1595 + y / density * .3565) * 43758.5453
        val seed = (random - floor(random)).toFloat()
        val edge = .17f + .83f * minOf(1f, ((px - .5f) / .59f).pow(2) + ((py - .48f) / .57f).pow(2))
        val a = px * 9f + py * 4f
        val b = py * 13f - px * 6f
        val c = px * 19f + py * 6f + seed * .38f
        Dot(x, y, edge * (.65f + .35f * seed), sin(a), cos(a), sin(b), cos(b), sin(c), cos(c))
    }
    private val levels = IntArray(dots.size)
    private val counts = IntArray(LEVEL_COUNT)
    private val offsets = IntArray(LEVEL_COUNT)
    private val points = FloatArray(2 * dots.size)
    private val scale = minOf(1f, MAX_MASK_EDGE.toFloat() / maxOf(bounds.width, bounds.height))
    private val maskWidth = (bounds.width * scale).roundToInt().coerceAtLeast(1)
    private val maskHeight = (bounds.height * scale).roundToInt().coerceAtLeast(1)
    private val frames = arrayOfNulls<Frame>(FRAME_COUNT)
    private val paints = List(LEVEL_COUNT) { level ->
        val strength = (level + .5f) / (LEVEL_COUNT - 1)
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            alpha = (strength * .53f * 255).roundToInt()
            strokeWidth = (1.45f + 1.8f * strength) * density
            strokeCap = Paint.Cap.SQUARE
        }
    }

    fun frame(tick: Int): Frame {
        val index = if (tick < FRAME_COUNT) tick else LOOP_TICKS - tick
        val phase = .5f * (1f - cos(index * Math.PI.toFloat() / (FRAME_COUNT - 1)))
        return frames[index] ?: render(phase).also { frames[index] = it }
    }

    private fun render(phase: Float): Frame {
        val a = 1.15f * sin(phase * .83f)
        val b = phase * .69f
        val c = -phase * 1.16f
        val sa = sin(a)
        val ca = cos(a)
        val sb = sin(b)
        val cb = cos(b)
        val sc = sin(c)
        val cc = cos(c)
        counts.fill(0)
        dots.forEachIndexed { index, dot ->
            val wave = .5f + .23f * (dot.sinA * ca + dot.cosA * sa) +
                .18f * (dot.sinB * cb + dot.cosB * sb) + .09f * (dot.sinC * cc + dot.cosC * sc)
            val strength = strengths[(wave * strengths.lastIndex).toInt().coerceIn(strengths.indices)] * dot.weight
            val level = (strength * counts.lastIndex).toInt().coerceIn(counts.indices)
            levels[index] = level
            counts[level] += 2
        }
        var next = 0
        counts.forEachIndexed { level, count -> offsets[level] = next; next += count }
        dots.forEachIndexed { index, dot ->
            val level = levels[index]
            val offset = offsets[level]
            points[offset] = dot.x
            points[offset + 1] = dot.y
            offsets[level] += 2
        }
        val mask = Bitmap.createBitmap(maskWidth, maskHeight, Bitmap.Config.ALPHA_8)
        val canvas = Canvas(mask)
        canvas.scale(maskWidth.toFloat() / bounds.width, maskHeight.toFloat() / bounds.height)
        for (level in 1 until LEVEL_COUNT) {
            if (counts[level] > 0) canvas.drawPoints(points, offsets[level] - counts[level], counts[level], paints[level])
        }
        return Frame(bounds, mask)
    }

    companion object {
        private const val LEVEL_COUNT = 32
        private const val MAX_MASK_EDGE = 720
        private const val FRAME_COUNT = 24
        const val LOOP_TICKS = (FRAME_COUNT - 1) * 2
        private val strengths = FloatArray(1025) { (it / 1024f).pow(1.65f) }
    }
}
