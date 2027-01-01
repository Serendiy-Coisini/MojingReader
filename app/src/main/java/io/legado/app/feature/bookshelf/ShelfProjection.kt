package io.legado.app.feature.bookshelf

import kotlin.math.roundToInt

internal fun snapShelfIndex(position: Double, slotsPerSecond: Float, count: Int): Int {
    require(count > 0)
    val glide = (slotsPerSecond * .09f).coerceIn(-5f, 5f)
    return (position - glide).roundToInt().coerceIn(0, count - 1)
}

/** Place an unvisited shelf near its leading edge with books on both sides. */
internal fun initialShelfFocus(saved: Int, count: Int): Int {
    require(count > 0)
    return if (saved < 0) minOf(5, count / 2) else saved.coerceAtMost(count - 1)
}
