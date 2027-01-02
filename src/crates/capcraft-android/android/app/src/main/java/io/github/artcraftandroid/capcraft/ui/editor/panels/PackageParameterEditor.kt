package io.github.artcraftandroid.capcraft.ui.editor.panels

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.application.editor.PackageParameterPresentation
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.json.JSONObject

/**
 * One package parameter rendered according to the manifest's declared storage shape.
 * Compound values are written using their documented dotted keys; they are never flattened
 * into a fake scalar slider.
 */
@Composable
internal fun PackageParameterEditor(
    parameter: PackageParameterPresentation,
    params: JSONObject,
    gesturePrefix: String,
    onValue: (String, Double, String) -> Unit,
    onBatch: (Map<String, Double>, Set<String>, String) -> Unit,
    onGestureStart: (String) -> Unit,
    onGestureEnd: (String, Boolean) -> Unit,
    onCommit: (String) -> Unit = {},
) {
    val gesture = "$gesturePrefix-${parameter.key}"
    val current = params.optDouble(parameter.key, parameter.default)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
        if (parameter.group.isNotBlank()) {
            Text(parameter.group, style = Type.Small.copy(color = Palette.TextSecondary))
        }
        when (parameter.kind) {
            "bool" -> Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(parameter.label, style = Type.Body.copy(color = Palette.Text), modifier = Modifier.weight(1f))
                Switch(
                    checked = current >= 0.5,
                    onCheckedChange = {
                        onGestureStart(gesture)
                        onValue(parameter.key, if (it) 1.0 else 0.0, gesture)
                        onCommit(gesture)
                        onGestureEnd(gesture, false)
                    },
                )
            }
            "enum" -> {
                var expanded by remember(parameter.key) { mutableStateOf(false) }
                val selectedIndex = parameter.values.indices.minByOrNull { abs(parameter.values[it] - current) }
                val selected = selectedIndex?.let { index ->
                    parameter.labels.getOrNull(index)?.takeIf { it.isNotBlank() } ?: parameter.values[index].toString()
                } ?: "Choose"
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(parameter.label, style = Type.Body.copy(color = Palette.Text), modifier = Modifier.weight(1f))
                    Box {
                        Text(
                            "$selected  ▾",
                            style = Type.Small.copy(color = Palette.Text),
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { expanded = true }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            parameter.values.forEachIndexed { index, option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(parameter.labels.getOrNull(index)?.takeIf { it.isNotBlank() } ?: option.toString())
                                    },
                                    onClick = {
                                        expanded = false
                                        onGestureStart(gesture)
                                        onValue(parameter.key, option, gesture)
                                        onCommit(gesture)
                                        onGestureEnd(gesture, false)
                                    },
                                )
                            }
                        }
                    }
                }
            }
            "float", "int" -> if (parameter.max > parameter.min && parameter.max < 1e6) {
                val shown = current.coerceIn(parameter.min, parameter.max)
                val step = parameter.step.takeIf { it > 0.0 } ?: 0.0
                ValueSlider(
                    value = shown.toFloat(),
                    range = parameter.min.toFloat()..parameter.max.toFloat(),
                    label = { value ->
                        val number = if (parameter.kind == "int" || step >= 1.0) value.roundToInt().toString()
                            else "%.2f".format(value)
                        number + parameter.unit
                    },
                    onChange = { value ->
                        val raw = if (parameter.kind == "int") value.roundToInt().toDouble() else value.toDouble()
                        val snapped = if (step > 0.0) {
                            (parameter.min + kotlin.math.round((raw - parameter.min) / step) * step)
                                .coerceIn(parameter.min, parameter.max)
                        } else raw
                        onValue(parameter.key, snapped, gesture)
                    },
                    onDone = { onCommit(gesture); onGestureEnd(gesture, false) },
                    title = parameter.label,
                    onStart = { onGestureStart(gesture) },
                    onCancel = { onGestureEnd(gesture, true) },
                )
            } else {
                UnsupportedParameter(parameter.label, parameter.kind)
            }
            "color" -> {
                val packed = current.coerceIn(0.0, 4_294_967_295.0).toLong()
                val channels = intArrayOf(
                    ((packed shr 24) and 0xff).toInt(),
                    ((packed shr 16) and 0xff).toInt(),
                    ((packed shr 8) and 0xff).toInt(),
                    (packed and 0xff).toInt(),
                )
                val swatch = Color(
                    red = channels[0] / 255f,
                    green = channels[1] / 255f,
                    blue = channels[2] / 255f,
                    alpha = channels[3] / 255f,
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(parameter.label, style = Type.Body.copy(color = Palette.Text), modifier = Modifier.weight(1f))
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)).background(swatch))
                    Spacer(Modifier.width(8.dp))
                    Text("#%08X".format(packed), style = Type.Small.copy(color = Palette.TextSecondary))
                }
                listOf("R", "G", "B", "A").forEachIndexed { channel, label ->
                    ValueSlider(
                        value = channels[channel].toFloat(),
                        range = 0f..255f,
                        label = { it.roundToInt().toString() },
                        onChange = { value ->
                            val next = channels.copyOf()
                            next[channel] = value.roundToInt().coerceIn(0, 255)
                            val packedNext = ((next[0].toLong() and 0xff) shl 24) or
                                ((next[1].toLong() and 0xff) shl 16) or
                                ((next[2].toLong() and 0xff) shl 8) or
                                (next[3].toLong() and 0xff)
                            onValue(parameter.key, packedNext.toDouble(), "$gesture-$label")
                        },
                        onDone = { onCommit("$gesture-$label"); onGestureEnd("$gesture-$label", false) },
                        title = label,
                        onStart = { onGestureStart("$gesture-$label") },
                        onCancel = { onGestureEnd("$gesture-$label", true) },
                    )
                }
            }
            "point" -> {
                val x = params.optDouble("${parameter.key}.x", 0.5).coerceIn(0.0, 1.0)
                val y = params.optDouble("${parameter.key}.y", 0.5).coerceIn(0.0, 1.0)
                Text(parameter.label, style = Type.Body.copy(color = Palette.Text), modifier = Modifier.padding(horizontal = 18.dp))
                ValueSlider(
                    x.toFloat(), 0f..1f, { "%.3f".format(it) },
                    { onValue("${parameter.key}.x", it.toDouble(), "$gesture-x") },
                    { onCommit("$gesture-x"); onGestureEnd("$gesture-x", false) }, title = "X",
                    onStart = { onGestureStart("$gesture-x") },
                    onCancel = { onGestureEnd("$gesture-x", true) },
                )
                ValueSlider(
                    y.toFloat(), 0f..1f, { "%.3f".format(it) },
                    { onValue("${parameter.key}.y", it.toDouble(), "$gesture-y") },
                    { onCommit("$gesture-y"); onGestureEnd("$gesture-y", false) }, title = "Y",
                    onStart = { onGestureStart("$gesture-y") },
                    onCancel = { onGestureEnd("$gesture-y", true) },
                )
            }
            "wheel" -> {
                val x = params.optDouble("${parameter.key}.x", 0.0).coerceIn(-1.0, 1.0)
                val y = params.optDouble("${parameter.key}.y", 0.0).coerceIn(-1.0, 1.0)
                val master = params.optDouble("${parameter.key}.m", parameter.default)
                    .coerceIn(parameter.min, parameter.max)
                Text(parameter.label, style = Type.Body.copy(color = Palette.Text), modifier = Modifier.padding(horizontal = 18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    ColourWheelPad(
                        x = x.toFloat(),
                        y = y.toFloat(),
                        onStart = { onGestureStart("$gesture-wheel") },
                        onChange = { nextX, nextY ->
                            onValue("${parameter.key}.x", nextX, "$gesture-wheel")
                            onValue("${parameter.key}.y", nextY, "$gesture-wheel")
                        },
                        onDone = { onCommit("$gesture-wheel"); onGestureEnd("$gesture-wheel", false) },
                        onCancel = { onGestureEnd("$gesture-wheel", true) },
                    )
                }
                ValueSlider(
                    master.toFloat(),
                    parameter.min.toFloat()..parameter.max.toFloat(),
                    { "%.2f".format(it) + parameter.unit },
                    { onValue("${parameter.key}.m", it.toDouble(), "$gesture-master") },
                    { onCommit("$gesture-master"); onGestureEnd("$gesture-master", false) },
                    title = "Master",
                    onStart = { onGestureStart("$gesture-master") },
                    onCancel = { onGestureEnd("$gesture-master", true) },
                )
            }
            "curve" -> CurveParameterEditor(
                parameter = parameter,
                params = params,
                gesturePrefix = gesture,
                onBatch = onBatch,
                onGestureStart = onGestureStart,
                onGestureEnd = onGestureEnd,
                onCommit = onCommit,
            )
            else -> UnsupportedParameter(parameter.label, parameter.kind)
        }
    }
}

@Composable
private fun UnsupportedParameter(label: String, kind: String) {
    Text(
        "$label · $kind editor is not available",
        style = Type.Small.copy(color = Palette.TextSecondary),
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
    )
}

/** A hue wheel whose puck writes the engine's normalized x/y coordinates. */
@Composable
private fun ColourWheelPad(
    x: Float,
    y: Float,
    onStart: () -> Unit,
    onChange: (Double, Double) -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    val hues = listOf(
        Color.Red, Color(0xffffc400), Color.Green, Color.Cyan,
        Color.Blue, Color.Magenta, Color.Red,
    )
    fun coordinates(position: Offset, width: Float, height: Float): Pair<Double, Double> {
        val radius = min(width, height) * 0.44f
        if (radius <= 0f) return 0.0 to 0.0
        val cx = width / 2f
        val cy = height / 2f
        var nx = (position.x - cx) / radius
        var ny = (cy - position.y) / radius
        val distance = sqrt(nx * nx + ny * ny)
        if (distance > 1f) {
            nx /= distance
            ny /= distance
        }
        return nx.toDouble() to ny.toDouble()
    }
    Canvas(
        Modifier.size(176.dp)
            .pointerInput(Unit) {
                detectTapGestures { position ->
                    val (nextX, nextY) = coordinates(position, size.width.toFloat(), size.height.toFloat())
                    onStart()
                    onChange(nextX, nextY)
                    onDone()
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { onStart() },
                    onDragEnd = { onDone() },
                    onDragCancel = onCancel,
                ) { change, _ ->
                    change.consume()
                    val (nextX, nextY) = coordinates(change.position, size.width.toFloat(), size.height.toFloat())
                    onChange(nextX, nextY)
                }
            },
    ) {
        val radius = min(size.width, size.height) * 0.44f
        val centre = Offset(size.width / 2f, size.height / 2f)
        drawCircle(brush = Brush.sweepGradient(hues), radius = radius, center = centre)
        drawCircle(Color(0xff242424), radius = radius * 0.12f, center = centre)
        drawCircle(Color.White.copy(alpha = 0.75f), radius = radius, center = centre, style = Stroke(2f))
        val puck = Offset(
            centre.x + x.coerceIn(-1f, 1f) * radius,
            centre.y - y.coerceIn(-1f, 1f) * radius,
        )
        drawLine(Color.Black.copy(alpha = 0.8f), centre, puck, strokeWidth = 3f)
        drawCircle(Color.Black, radius = 9f, center = puck)
        drawCircle(Color.White, radius = 6f, center = puck)
    }
}

private data class CurveControlPoint(val index: Int, val x: Double, val y: Double)

/**
 * The curve package stores up to eight numbered x/y pairs. This editor keeps the
 * endpoints, lets users adjust interior points, and writes only the documented dotted keys.
 */
@Composable
private fun CurveParameterEditor(
    parameter: PackageParameterPresentation,
    params: JSONObject,
    gesturePrefix: String,
    onBatch: (Map<String, Double>, Set<String>, String) -> Unit,
    onGestureStart: (String) -> Unit,
    onGestureEnd: (String, Boolean) -> Unit,
    onCommit: (String) -> Unit,
) {
    val key = parameter.key
    val prefix = "$key."
    val stored = (0 until 8).mapNotNull { index ->
        val xKey = "$prefix$index.x"
        val yKey = "$prefix$index.y"
        if (!params.has(xKey) || !params.has(yKey)) null
        else CurveControlPoint(index, params.optDouble(xKey).coerceIn(0.0, 1.0), params.optDouble(yKey).coerceIn(0.0, 1.0))
    }.sortedBy { it.x }
    val points = if (stored.size >= 2) stored else listOf(
        CurveControlPoint(0, 0.0, 0.0),
        CurveControlPoint(7, 1.0, 1.0),
    )
    val pointKeys = stored.map { it.index }.toSet()

    fun seededChanges(extra: Map<String, Double>): Map<String, Double> {
        if (stored.size >= 2) return extra
        return mapOf(
            "$prefix" + "0.x" to 0.0,
            "$prefix" + "0.y" to 0.0,
            "$prefix" + "7.x" to 1.0,
            "$prefix" + "7.y" to 1.0,
        ) + extra
    }
    val seededRemovals = if (stored.size < 2) {
        (0 until 8).flatMap { index ->
            listOf("$prefix$index.x", "$prefix$index.y")
        }.toSet()
    } else emptySet()

    Text(parameter.label, style = Type.Body.copy(color = Palette.Text), modifier = Modifier.padding(horizontal = 18.dp))
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(116.dp)) {
        val left = 4f
        val top = 4f
        val width = size.width - 8f
        val height = size.height - 8f
        for (step in 0..4) {
            val t = step / 4f
            drawLine(Color(0xff444444), Offset(left + width * t, top), Offset(left + width * t, top + height), 1f)
            drawLine(Color(0xff444444), Offset(left, top + height * t), Offset(left + width, top + height * t), 1f)
        }
        val path = Path()
        points.forEachIndexed { index, point ->
            val at = Offset(left + point.x.toFloat() * width, top + (1f - point.y.toFloat()) * height)
            if (index == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
        }
        drawPath(path, Palette.Accent, style = Stroke(width = 2.5f))
        points.forEach { point ->
            drawCircle(Color.White, 5f, Offset(left + point.x.toFloat() * width, top + (1f - point.y.toFloat()) * height))
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Control points · ${points.size}/8", style = Type.Small.copy(color = Palette.TextSecondary), modifier = Modifier.weight(1f))
        Text(
            "Add point",
            style = Type.Small.copy(color = if (points.size < 8) Palette.Text else Palette.TextSecondary),
            modifier = Modifier.clip(RoundedCornerShape(6.dp))
                .clickable(enabled = points.size < 8) {
                    val gaps = points.zipWithNext().mapIndexed { index, pair ->
                        Triple(index, pair.first, pair.second)
                    }
                    val widest = gaps.maxByOrNull { it.third.x - it.second.x } ?: return@clickable
                    val x = (widest.second.x + widest.third.x) / 2.0
                    val y = (widest.second.y + widest.third.y) / 2.0
                    val used = if (stored.size < 2) setOf(0, 7) else pointKeys
                    val newIndex = (0 until 8).firstOrNull { it !in used } ?: return@clickable
                    val additions = if (stored.size < 2) {
                        seededChanges(mapOf("$prefix$newIndex.x" to x, "$prefix$newIndex.y" to y))
                    } else {
                        mapOf("$prefix$newIndex.x" to x, "$prefix$newIndex.y" to y)
                    }
                    val gesture = "$gesturePrefix-add"
                    onGestureStart(gesture)
                    onBatch(additions, seededRemovals, gesture)
                    onCommit(gesture)
                    onGestureEnd(gesture, false)
                }
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
    points.forEachIndexed { position, point ->
        val isEndpoint = position == 0 || position == points.lastIndex
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Point ${position + 1}", style = Type.Small.copy(color = Palette.Text))
                Spacer(Modifier.weight(1f))
                if (!isEndpoint && point.index in pointKeys) {
                    Text(
                        "Remove",
                        style = Type.Small.copy(color = Palette.TextSecondary),
                        modifier = Modifier.clickable {
                            val gesture = "$gesturePrefix-remove"
                            onGestureStart(gesture)
                            onBatch(
                                emptyMap(),
                                setOf("$prefix${point.index}.x", "$prefix${point.index}.y"),
                                gesture,
                            )
                            onCommit(gesture)
                            onGestureEnd(gesture, false)
                        }.padding(6.dp),
                    )
                }
            }
            if (!isEndpoint && position > 0 && position < points.lastIndex) {
                val low = (points[position - 1].x + 0.001).toFloat()
                val high = (points[position + 1].x - 0.001).toFloat()
                if (high > low) {
                    val gesture = "$gesturePrefix-${point.index}-x"
                    ValueSlider(
                        point.x.toFloat(), low..high, { "%.3f".format(it) },
                        { value ->
                            onBatch(
                                seededChanges(mapOf("$prefix${point.index}.x" to value.toDouble())),
                                emptySet(),
                                gesture,
                            )
                        },
                        { onCommit(gesture); onGestureEnd(gesture, false) },
                        title = "X",
                        onStart = { onGestureStart(gesture) },
                        onCancel = { onGestureEnd(gesture, true) },
                    )
                }
            }
            if (!isEndpoint) {
                val yGesture = "$gesturePrefix-${point.index}-y"
                ValueSlider(
                    point.y.toFloat(), 0f..1f, { "%.3f".format(it) },
                    { value ->
                        onBatch(
                            seededChanges(mapOf("$prefix${point.index}.y" to value.toDouble())),
                            emptySet(),
                            yGesture,
                        )
                    },
                    { onCommit(yGesture); onGestureEnd(yGesture, false) },
                    title = "Y",
                    onStart = { onGestureStart(yGesture) },
                    onCancel = { onGestureEnd(yGesture, true) },
                )
            } else {
                Text(
                    "Endpoint · X ${"%.3f".format(point.x)} · Y ${"%.3f".format(point.y)}",
                    style = Type.Tiny.copy(color = Palette.TextSecondary),
                    modifier = Modifier.padding(horizontal = 22.dp),
                )
            }
        }
    }
}
