package tv.airplay.ui.graphics

import kotlin.math.roundToInt

fun fitSize(width: Int, height: Int, maxWidth: Int, maxHeight: Int): Pair<Int, Int> {
    require(width > 0 && height > 0 && maxWidth > 0 && maxHeight > 0)
    val scale = minOf(maxWidth.toDouble() / width, maxHeight.toDouble() / height)
    return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
}
