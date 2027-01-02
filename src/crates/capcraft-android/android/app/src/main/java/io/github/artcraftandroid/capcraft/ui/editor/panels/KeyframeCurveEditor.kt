package io.github.artcraftandroid.capcraft.ui.editor.panels

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import io.github.artcraftandroid.capcraft.ui.editor.EditorViewModel
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.roundToInt

private data class ClipCurveKey(
    val at: Double,
    val value: Double,
    val ease: List<Double>,
)

private val ClipEasePresets = listOf(
    "Linear" to listOf(0.0, 0.0, 1.0, 1.0),
    "In" to listOf(0.42, 0.0, 1.0, 1.0),
    "Out" to listOf(0.0, 0.0, 0.58, 1.0),
    "In · Out" to listOf(0.42, 0.0, 0.58, 1.0),
)

@Composable
fun KeyframeEaseControls(
    ease: List<Double>,
    onChange: (List<Double>) -> Unit,
    onStart: () -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    val points = remember(ease) {
        if (ease.size == 4 && ease.all { it.isFinite() }) ease.toList()
        else ClipEasePresets.first().second
    }
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text("Custom Bezier", style = Type.Tiny.copy(color = Palette.TextSecondary))
        ValueSlider(points[0].toFloat().coerceIn(0f, 1f), 0f..1f, { "%.2f".format(it) }, {
            onChange(points.toMutableList().also { values -> values[0] = it.toDouble() })
        }, onDone, title = "X1", onStart = onStart, onCancel = onCancel)
        ValueSlider(points[1].toFloat().coerceIn(-1f, 2f), -1f..2f, { "%.2f".format(it) }, {
            onChange(points.toMutableList().also { values -> values[1] = it.toDouble() })
        }, onDone, title = "Y1", onStart = onStart, onCancel = onCancel)
        ValueSlider(points[2].toFloat().coerceIn(0f, 1f), 0f..1f, { "%.2f".format(it) }, {
            onChange(points.toMutableList().also { values -> values[2] = it.toDouble() })
        }, onDone, title = "X2", onStart = onStart, onCancel = onCancel)
        ValueSlider(points[3].toFloat().coerceIn(-1f, 2f), -1f..2f, { "%.2f".format(it) }, {
            onChange(points.toMutableList().also { values -> values[3] = it.toDouble() })
        }, onDone, title = "Y2", onStart = onStart, onCancel = onCancel)
    }
}

private fun clipCurveRange(property: String): ClosedFloatingPointRange<Float> = when (property) {
    "scale" -> 0.05f..8f
    "offsetX", "offsetY" -> -3f..3f
    "maskX", "maskY" -> -2f..2f
    "rotation" -> -1440f..1440f
    "maskRotation" -> -1440f..1440f
    "maskWidth", "maskHeight" -> 0.01f..4f
    "volume" -> 0f..10f
    else -> 0f..1f
}

private fun cubicCoordinate(a: Double, b: Double, t: Double): Double {
    val u = 1.0 - t
    return 3.0 * u * u * t * a + 3.0 * u * t * t * b + t * t * t
}

/** Mirrors the engine's cubic-Bezier timing function for the graph drawing only. */
private fun clipEase(progress: Double, ease: List<Double>): Double {
    val points = if (ease.size == 4) ease else ClipEasePresets.first().second
    val x = progress.coerceIn(0.0, 1.0)
    var low = 0.0
    var high = 1.0
    repeat(22) {
        val middle = (low + high) / 2.0
        if (cubicCoordinate(points[0], points[2], middle) < x) low = middle else high = middle
    }
    return cubicCoordinate(points[1], points[3], (low + high) / 2.0)
}

private fun clipCurveValue(keys: List<ClipCurveKey>, at: Double, fallback: Double): Double {
    if (keys.isEmpty()) return fallback
    if (at <= keys.first().at) return keys.first().value
    if (at >= keys.last().at) return keys.last().value
    val index = keys.indexOfFirst { it.at >= at }.coerceAtLeast(1)
    val before = keys[index - 1]
    val after = keys[index]
    val span = (after.at - before.at).coerceAtLeast(1e-9)
    val eased = clipEase((at - before.at) / span, after.ease)
    return before.value + (after.value - before.value) * eased
}

/**
 * A compact property curve editor. All writes are typed coordinator mutations; the graph is a
 * visual aid, while sampled values come from the native evaluator used by preview and export.
 */
@Composable
fun KeyframeCurveEditor(vm: EditorViewModel, clipId: String) {
    val clip = vm.clip(clipId) ?: return
    val json = remember(clip.json) { vm.clipJson(clipId) }
    val maskJson = json?.optJSONObject("mask")
    val savedKeys = json?.optJSONArray("keys") ?: JSONArray()
    val hasMaskKeys = (0 until savedKeys.length()).any { index ->
        savedKeys.optJSONObject(index)?.optString("property")?.startsWith("mask") == true
    }
    val maskProperties = if (maskJson != null || hasMaskKeys) {
        listOf("maskX", "maskY", "maskWidth", "maskHeight", "maskRotation", "maskRoundness", "maskFeather")
    } else {
        emptyList()
    }
    val properties = if (clip.kind == "audio") {
        listOf("volume")
    } else {
        listOf("scale", "offsetX", "offsetY", "rotation", "opacity", "volume") + maskProperties
    }
    var property by remember(clipId) { mutableStateOf(properties.first()) }
    if (property !in properties) property = properties.first()
    val range = clipCurveRange(property)
    val base = remember(clip.json, property) {
        val fallback = when (property) {
            "scale" -> 1.0
            "volume" -> clip.volume
            "opacity" -> 1.0
            "maskWidth", "maskHeight" -> 0.66
            else -> 0.0
        }
        val maskField = property.removePrefix("mask").replaceFirstChar { it.lowercase() }
        val value = if (property.startsWith("mask")) {
            maskJson?.optDouble(maskField, fallback) ?: fallback
        } else {
            json?.optDouble(property, fallback) ?: fallback
        }
        value
    }
    val keys = remember(clip.json, property) {
        val source = json?.optJSONArray("keys") ?: JSONArray()
        (0 until source.length()).mapNotNull { index ->
            val item = source.optJSONObject(index) ?: return@mapNotNull null
            if (item.optString("property") != property) return@mapNotNull null
            val ease = item.optJSONArray("ease")?.let { array ->
                (0 until array.length()).map { array.optDouble(it) }
            } ?: ClipEasePresets.first().second
            ClipCurveKey(item.optDouble("at").coerceIn(0.0, 1.0), item.optDouble("value"), ease)
        }.sortedBy { it.at }
    }
    val at = ((vm.playhead - clip.startUs).toDouble() / clip.durationUs.coerceAtLeast(1L)).coerceIn(0.0, 1.0)
    val tolerance = 33_334.0 / clip.durationUs.coerceAtLeast(33_334L)
    val currentKey = keys.minByOrNull { abs(it.at - at) }?.takeIf { abs(it.at - at) <= tolerance }
    val sampled by produceState(base, clipId, property, vm.playhead, vm.timeline?.revision) {
        value = vm.sampleClipProperty(clipId, property, vm.playhead) ?: base
    }
    var held by remember(clipId, property) { mutableFloatStateOf(Float.NaN) }
    var ease by remember(clipId, property) {
        mutableStateOf(currentKey?.ease ?: ClipEasePresets.last().second)
    }
    LaunchedEffect(property, currentKey?.at, currentKey?.ease) {
        if (currentKey != null) ease = currentKey.ease
    }
    val displayed = if (held.isNaN()) sampled.toFloat() else held
    val graphFallback = base
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            properties.forEach { name ->
                val selected = property == name
                Text(
                    name,
                    style = Type.Small.copy(color = if (selected) Palette.Accent else Palette.TextSecondary),
                    modifier = Modifier
                        .background(if (selected) Color(0x223BC9D8) else Color(0x223A3A3A))
                        .clickable {
                            property = name
                            held = Float.NaN
                        }
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                )
            }
        }

        Canvas(
            Modifier
                .fillMaxWidth()
                .height(142.dp)
                .background(Color(0xFF202020))
                .pointerInput(clipId, property, range) {
                    detectTapGestures { point ->
                        val fraction = (point.x / size.width).coerceIn(0f, 1f).toDouble()
                        val y = 1.0 - (point.y / size.height).coerceIn(0f, 1f)
                        val picked = range.start.toDouble() + y * (range.endInclusive - range.start).toDouble()
                        vm.setClipKeyframe(clipId, property, fraction, picked, ease)
                    }
                },
        ) {
            val width = size.width
            val height = size.height
            val min = range.start.toDouble()
            val max = range.endInclusive.toDouble()
            fun xOf(atValue: Double) = (atValue.coerceIn(0.0, 1.0) * width).toFloat()
            fun yOf(value: Double) = (height - ((value - min) / (max - min).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0) * height).toFloat()

            for (line in 0..4) {
                val y = height * line / 4f
                drawLine(Color(0xFF393939), Offset(0f, y), Offset(width, y), strokeWidth = 1f)
            }
            for (line in 0..4) {
                val x = width * line / 4f
                drawLine(Color(0xFF303030), Offset(x, 0f), Offset(x, height), strokeWidth = 1f)
            }

            val path = Path()
            val steps = 100
            for (step in 0..steps) {
                val fraction = step.toDouble() / steps
                val value = clipCurveValue(keys, fraction, graphFallback)
                val point = Offset(xOf(fraction), yOf(value))
                if (step == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
            }
            drawPath(path, Palette.Accent, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5f))

            keys.forEach { item ->
                drawCircle(
                    color = Color.White,
                    radius = 5f,
                    center = Offset(xOf(item.at), yOf(item.value)),
                )
            }
            drawLine(
                Color(0xAAFFFFFF),
                Offset(xOf(at), 0f),
                Offset(xOf(at), height),
                strokeWidth = 1.3f,
            )
        }
        Text(
            "Playhead %.3f · value %s · %d keys".format(at, "%.3f".format(sampled), keys.size),
            style = Type.Tiny.copy(color = Palette.TextSecondary),
        )
        ValueSlider(
            value = displayed.coerceIn(range.start, range.endInclusive),
            range = range,
            label = { "%.3f".format(it) },
            onChange = { value ->
                held = value
                vm.setClipKeyframe(clipId, property, at, value.toDouble(), ease, gestureId = "curve-$property")
            },
            onDone = {
                held = Float.NaN
                vm.endGesture("curve-$property")
            },
            onStart = { vm.beginGesture("curve-$property") },
            onCancel = {
                held = Float.NaN
                vm.endGesture("curve-$property", cancelled = true)
            },
            title = "Value",
        )

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (currentKey == null) "Add at playhead" else "Update key", style = Type.Small.copy(color = Palette.Accent),
                modifier = Modifier.clickable {
                    vm.setClipKeyframe(clipId, property, at, sampled, ease)
                }.padding(vertical = 6.dp))
            if (currentKey != null) {
                Text("Remove key", style = Type.Small.copy(color = Palette.TextSecondary),
                    modifier = Modifier.clickable { vm.clearClipKeyframe(clipId, property, currentKey.at) }.padding(vertical = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            if (keys.isNotEmpty()) {
                Text("Clear track", style = Type.Small.copy(color = Palette.TextSecondary),
                    modifier = Modifier.clickable { vm.clearClipKeyframeTrack(clipId, property) }.padding(vertical = 6.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Ease", style = Type.Tiny.copy(color = Palette.TextSecondary))
            ClipEasePresets.forEach { (name, points) ->
                val selected = ease.zip(points).all { (a, b) -> abs(a - b) < 0.005 }
                Text(
                    name,
                    style = Type.Tiny.copy(color = if (selected) Palette.Accent else Palette.TextSecondary),
                    modifier = Modifier.clickable {
                        ease = points
                        currentKey?.let { key ->
                            vm.setClipKeyframe(clipId, property, key.at, key.value, points)
                        }
                    }.padding(horizontal = 2.dp, vertical = 4.dp),
                )
            }
        }
        if (currentKey != null) {
            KeyframeEaseControls(
                ease = ease,
                onChange = { points ->
                    ease = points
                    vm.setClipKeyframe(clipId, property, currentKey.at, currentKey.value, points, "curve-ease-$property")
                },
                onStart = { vm.beginGesture("curve-ease-$property") },
                onDone = { vm.endGesture("curve-ease-$property") },
                onCancel = { vm.endGesture("curve-ease-$property", cancelled = true) },
            )
        }
        Text(
            "Tap the curve to add a key; use the slider to update the playhead key. Preview/export sampling remains native.",
            style = Type.Tiny.copy(color = Palette.TextSecondary),
        )
    }
}
