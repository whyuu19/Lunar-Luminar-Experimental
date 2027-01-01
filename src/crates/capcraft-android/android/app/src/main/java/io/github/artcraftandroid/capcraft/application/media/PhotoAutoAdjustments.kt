package io.github.artcraftandroid.capcraft.application.media

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Estimates exposure, contrast and colour adjustments from a decoded frame histogram. */
internal fun calculateAutoAdjustments(frame: Bitmap): Map<String, Int> {
    val w = frame.width
    val h = frame.height
    val px = IntArray(w * h)
    frame.getPixels(px, 0, w, 0, 0, w, h)
    val n = px.size.coerceAtLeast(1)
    val lum = FloatArray(px.size)
    var sr = 0.0
    var sg = 0.0
    var sb = 0.0
    var chroma = 0.0
    for (i in px.indices) {
        val c = px[i]
        val r = (c shr 16 and 255) / 255f
        val g = (c shr 8 and 255) / 255f
        val b = (c and 255) / 255f
        lum[i] = 0.2126f * r + 0.7152f * g + 0.0722f * b
        sr += r
        sg += g
        sb += b
        chroma += (max(r, max(g, b)) - min(r, min(g, b))).toDouble()
    }
    lum.sort()
    val lo = lum[(n * 0.02).toInt().coerceIn(0, n - 1)]
    val hi = lum[(n * 0.98).toInt().coerceIn(0, n - 1)]
    val mid = lum[n / 2]
    val out = linkedMapOf<String, Int>()
    val brightness = ((0.47f - mid) * 110).coerceIn(-30f, 30f)
    if (abs(brightness) >= 3) out["brightness"] = brightness.roundToInt()
    val contrast = ((0.82f - (hi - lo)) * 80).coerceIn(-15f, 35f)
    if (abs(contrast) >= 3) out["contrast"] = contrast.roundToInt()
    if (hi > 0.96f) out["highlights"] = -20
    if (lo < 0.04f) out["shadows"] = 20
    val saturation = ((0.28 - chroma / n) * 80).coerceIn(0.0, 25.0)
    if (saturation >= 3) out["saturation"] = saturation.roundToInt()
    val g = (sg / n).coerceAtLeast(0.02)
    // a warm cast is cooled by a higher kelvin, a green one pushed towards magenta
    val warmth = (sr - sb) / n / g
    if (abs(warmth) > 0.04) out["temperature"] = (6500 + warmth * 5000).coerceIn(5000.0, 8500.0).roundToInt()
    val green = (sg / n - (sr + sb) / n / 2) / g
    if (abs(green) > 0.04) out["tint"] = (green * 150).coerceIn(-30.0, 30.0).roundToInt()
    return out
}
