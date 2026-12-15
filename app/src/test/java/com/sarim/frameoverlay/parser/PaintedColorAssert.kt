package com.sarim.frameoverlay.parser

import android.graphics.Color
import org.junit.Assert.assertTrue

/**
 * Gouache fills scale a palette colour's brightness per pixel (pigment, streaks, form light) but
 * never change its hue. True when [actual] is opaque [expected] at a painted brightness of 0.7..1.3.
 */
internal fun isPaintedShade(expected: Int, actual: Int): Boolean {
    if (Color.alpha(actual) != 255 || Color.alpha(expected) != 255) return false
    val e = intArrayOf(Color.red(expected), Color.green(expected), Color.blue(expected))
    val a = intArrayOf(Color.red(actual), Color.green(actual), Color.blue(actual))
    val f = a.sum().toFloat() / e.sum().coerceAtLeast(1)
    return f in 0.7f..1.3f && e.indices.all { kotlin.math.abs(a[it] - e[it] * f) <= 4f }
}

internal fun assertPaintedColor(message: String, expected: Int, actual: Int) =
    assertTrue("$message: expected a painted shade of #${Integer.toHexString(expected)} but was #${Integer.toHexString(actual)}", isPaintedShade(expected, actual))

internal fun assertPaintedColor(expected: Int, actual: Int) = assertPaintedColor("Unexpected painted colour", expected, actual)
