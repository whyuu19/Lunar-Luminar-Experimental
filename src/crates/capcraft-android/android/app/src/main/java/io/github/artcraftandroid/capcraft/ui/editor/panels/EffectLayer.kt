package io.github.artcraftandroid.capcraft.ui.editor.panels

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.ui.editor.RowKind
import io.github.artcraftandroid.capcraft.ui.Glyph
import io.github.artcraftandroid.capcraft.ui.LucideIcons
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import io.github.artcraftandroid.capcraft.ui.editor.EditorViewModel
import io.github.artcraftandroid.capcraft.ui.editor.Thumbs
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.roundToInt

private data class EffectParameterKey(val at: Double, val value: Double, val ease: List<Double>)

/**
 * What an effect on the timeline treats, as the reference's Object sheet asks: every picture
 * beneath it, overlays too, or the main track alone (where a new effect starts). The engine's
 * effects treat what lies under their row, so a choice moves the effect under the overlays or
 * over them; one overlay alone is not something a row can single out.
 */
@Composable
fun EffectObjectPanel(vm: EditorViewModel) {
    val clip = vm.selectedClip?.takeIf { it.kind == "layer" } ?: run { vm.panel = null; return }
    val all = vm.rowOf(clip.id)?.allVideos == true
    // the main track's picture where the effect starts
    val main = vm.timeline?.rows?.firstOrNull { it.kind == RowKind.MAIN }?.clips
        ?.firstOrNull { clip.startUs >= it.startUs && clip.startUs < it.startUs + it.durationUs }
        ?: vm.timeline?.rows?.firstOrNull { it.kind == RowKind.MAIN }?.clips?.firstOrNull()
    @Suppress("UNUSED_VARIABLE") val thumbs = Thumbs.version.intValue
    val bitmap = main?.let { cutFrame(it, end = false) }
    val picture = remember(bitmap) { bitmap?.asImageBitmap() }

    fun choose(every: Boolean) {
        if (every != all) vm.setLayerReach(clip.id, every)
    }

    PanelFrame("Object", vm, height = 200.dp) {
        Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            ChoiceTile("All videos", selected = all, onClick = { choose(true) }) {
                Glyph(LucideIcons.Database, Palette.Text, size = 24.dp)
            }
            ChoiceTile("Main video", selected = !all, onClick = { choose(false) }) {
                picture?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    ?: Glyph(LucideIcons.Film, Palette.Text, size = 24.dp)
            }
        }
    }
}

/** A small editable effect-parameter curve. Tapping sets/replaces a key at that fraction and value. */
@Composable
private fun EffectParameterCurveGraph(
    keys: List<EffectParameterKey>,
    range: ClosedFloatingPointRange<Float>,
    playhead: Double,
    onPick: (Double, Double) -> Unit,
) {
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .pointerInput(keys, range) {
                detectTapGestures { point ->
                    val at = (point.x / size.width).coerceIn(0f, 1f).toDouble()
                    val fraction = 1.0 - (point.y / size.height).coerceIn(0f, 1f)
                    val value = range.start + fraction * (range.endInclusive - range.start)
                    onPick(at, value.toDouble())
                }
            },
    ) {
        val width = size.width
        val height = size.height
        val min = range.start.toDouble()
        val max = range.endInclusive.toDouble()
        fun xOf(at: Double) = (at.coerceIn(0.0, 1.0) * width).toFloat()
        fun yOf(value: Double) = (height - ((value - min) / (max - min).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0) * height).toFloat()
        drawLine(Color(0xFF383838), Offset(0f, height / 2f), Offset(width, height / 2f), strokeWidth = 1f)
        val path = Path()
        for (step in 0..64) {
            val at = step / 64.0
            val value = when {
                at <= keys.first().at -> keys.first().value
                at >= keys.last().at -> keys.last().value
                else -> {
                    val index = keys.indexOfFirst { it.at >= at }.coerceAtLeast(1)
                    val before = keys[index - 1]
                    val after = keys[index]
                    val fraction = ((at - before.at) / (after.at - before.at).coerceAtLeast(1e-9)).coerceIn(0.0, 1.0)
                    val points = after.ease.takeIf { it.size == 4 } ?: listOf(0.0, 0.0, 1.0, 1.0)
                    var low = 0.0
                    var high = 1.0
                    repeat(18) {
                        val t = (low + high) / 2.0
                        val u = 1.0 - t
                        val x = 3 * u * u * t * points[0] + 3 * u * t * t * points[2] + t * t * t
                        if (x < fraction) low = t else high = t
                    }
                    val t = (low + high) / 2.0
                    val u = 1.0 - t
                    val eased = 3 * u * u * t * points[1] + 3 * u * t * t * points[3] + t * t * t
                    before.value + (after.value - before.value) * eased
                }
            }
            val x = xOf(at)
            val y = yOf(value)
            if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, Palette.Accent, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f))
        keys.forEach { key ->
            drawCircle(Color.White, radius = 3.5f, center = Offset(xOf(key.at), yOf(key.value)))
        }
        drawLine(Color(0xAAFFFFFF), Offset(xOf(playhead), 0f), Offset(xOf(playhead), height), strokeWidth = 1f)
    }
}

/** The document keys that form an animatable package parameter. */
private fun animationChannels(parameter: io.github.artcraftandroid.capcraft.application.editor.PackageParameterPresentation): List<Triple<String, String, Double>> =
    when (parameter.kind) {
        "point" -> listOf(
            Triple("${parameter.key}.x", "X", 0.5),
            Triple("${parameter.key}.y", "Y", 0.5),
        )
        "wheel" -> listOf(
            Triple("${parameter.key}.x", "Puck X", 0.0),
            Triple("${parameter.key}.y", "Puck Y", 0.0),
            Triple("${parameter.key}.m", "Master", parameter.default),
        )
        "curve" -> emptyList()
        else -> listOf(Triple(parameter.key, parameter.label, parameter.default))
    }

/** Presents the value sampled at the current playhead for animatable compound/scalar controls. */
@Composable
internal fun sampledPackageParameterValues(
    vm: EditorViewModel,
    clip: ClipView,
    effectId: String,
    parameter: io.github.artcraftandroid.capcraft.application.editor.PackageParameterPresentation,
    params: JSONObject,
): JSONObject {
    val channels = remember(parameter.key, parameter.kind, parameter.default) { animationChannels(parameter) }
    val sampled by produceState(
        initialValue = JSONObject(params.toString()),
        clip.id,
        effectId,
        parameter.key,
        vm.playhead,
        clip.json,
        params.toString(),
    ) {
        val next = JSONObject(params.toString())
        if (parameter.animate) {
            channels.forEach { (key, _, fallback) ->
                vm.sampleEffectParameter(clip.id, effectId, key, fallback)?.let { next.put(key, it) }
            }
        }
        value = next
    }
    return sampled
}

/** Keyframe add/remove controls for animatable non-slider package parameters. */
@Composable
internal fun CompoundParameterKeyControls(
    vm: EditorViewModel,
    clip: ClipView,
    effectId: String,
    parameter: io.github.artcraftandroid.capcraft.application.editor.PackageParameterPresentation,
    params: JSONObject,
) {
    if (!parameter.animate) return
    val channels = remember(parameter.key, parameter.kind, parameter.default) { animationChannels(parameter) }
    if (channels.isEmpty()) return
    val at = ((vm.playhead - clip.startUs).toDouble() / clip.durationUs.coerceAtLeast(1L)).coerceIn(0.0, 1.0)
    val tolerance = 33_334.0 / clip.durationUs.coerceAtLeast(33_334L)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        channels.forEach { (key, label, fallback) ->
            val keyTrack = remember(clip.json, key) {
                val chain = vm.clipJson(clip.id)?.optJSONArray("videoEffects")
                val link = (0 until (chain?.length() ?: 0))
                    .mapNotNull { chain?.optJSONObject(it) }
                    .firstOrNull { it.optString("id") == effectId }
                val records = link?.optJSONObject("keys")?.optJSONArray(key)
                (0 until (records?.length() ?: 0)).mapNotNull { index ->
                    records?.optJSONObject(index)?.let { record ->
                        val easing = record.optJSONArray("ease")
                        val ease = if (easing?.length() == 4) {
                            (0 until 4).map { easing.optDouble(it) }
                        } else listOf(0.0, 0.0, 1.0, 1.0)
                        EffectParameterKey(record.optDouble("at"), record.optDouble("value"), ease)
                    }
                }.sortedBy { it.at }
            }
            val currentKey = keyTrack.minByOrNull { abs(it.at - at) }
                ?.takeIf { abs(it.at - at) <= tolerance }
            val sampled by produceState(params.optDouble(key, fallback), clip.id, effectId, key, vm.playhead, clip.json) {
                value = vm.sampleEffectParameter(clip.id, effectId, key, fallback) ?: params.optDouble(key, fallback)
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = Type.Tiny.copy(color = Palette.TextSecondary), modifier = Modifier.weight(1f))
                Text(
                    if (currentKey != null) "◆ Key" else "◇ Key",
                    style = Type.Tiny.copy(color = if (currentKey != null) Palette.Accent else Palette.TextSecondary),
                    modifier = Modifier.clickable {
                        if (currentKey != null) {
                            vm.clearEffectKeyframe(clip.id, effectId, key, currentKey.at)
                        } else {
                            vm.setEffectKeyframe(clip.id, effectId, key, at, sampled)
                        }
                    }.padding(horizontal = 6.dp, vertical = 4.dp),
                )
                if (keyTrack.isNotEmpty()) {
                    Text(
                        "Clear",
                        style = Type.Tiny.copy(color = Palette.TextSecondary),
                        modifier = Modifier.clickable {
                            vm.clearEffectKeyframeTrack(clip.id, effectId, key)
                        }.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

/**
 * An effect's own settings on the timeline, each on its slider, as the reference's Adjust sheet
 * for an effect: Reset at the left of the title, the tick at the right.
 */
@Composable
fun LayerAdjustPanel(vm: EditorViewModel) {
    val clip = vm.selectedClip?.takeIf { it.kind == "layer" } ?: run { vm.panel = null; return }
    val p = rememberPackages(vm, "effect").firstOrNull { it.id == clip.effectId }
    if (p == null) {
        PanelFrame("Effect unavailable", vm, height = 156.dp) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Package “${clip.effectId}” is not available in this build.", style = Type.Body)
                Text("The project link is preserved. Restore a compatible package or choose another effect; the editor will not silently replace it.", style = Type.Small.copy(color = Palette.TextSecondary))
            }
        }
        return
    }
    val knobs = p.params
    val params = remember(clip.json) {
        val chain = vm.clipJson(clip.id)?.optJSONArray("videoEffects")
        (0 until (chain?.length() ?: 0)).map { chain!!.getJSONObject(it) }
            .firstOrNull { it.optString("id") == p.id }?.optJSONObject("params") ?: JSONObject()
    }

    fun reset() {
        val curveRemovals = linkedSetOf<String>()
        knobs.forEach { parameter ->
            when (parameter.kind) {
                "wheel" -> {
                    listOf("x", "y").forEach { axis ->
                        val key = "${parameter.key}.$axis"
                        vm.clearEffectKeyframeTrack(clip.id, p.id, key, "effect-reset")
                    }
                    vm.clearEffectKeyframeTrack(clip.id, p.id, "${parameter.key}.m", "effect-reset")
                    setKnob(vm, clip.id, p.id, "${parameter.key}.x", 0.0, "effect-reset")
                    setKnob(vm, clip.id, p.id, "${parameter.key}.y", 0.0, "effect-reset")
                    setKnob(vm, clip.id, p.id, "${parameter.key}.m", parameter.default, "effect-reset")
                }
                "point" -> {
                    vm.clearEffectKeyframeTrack(clip.id, p.id, "${parameter.key}.x", "effect-reset")
                    vm.clearEffectKeyframeTrack(clip.id, p.id, "${parameter.key}.y", "effect-reset")
                    setKnob(vm, clip.id, p.id, "${parameter.key}.x", 0.5, "effect-reset")
                    setKnob(vm, clip.id, p.id, "${parameter.key}.y", 0.5, "effect-reset")
                }
                "curve" -> (0 until 8).forEach { index ->
                    curveRemovals += "${parameter.key}.$index.x"
                    curveRemovals += "${parameter.key}.$index.y"
                }
                else -> {
                    vm.clearEffectKeyframeTrack(clip.id, p.id, parameter.key, "effect-reset")
                    setKnob(vm, clip.id, p.id, parameter.key, parameter.default, "effect-reset")
                }
            }
        }
        if (curveRemovals.isNotEmpty()) {
            setCompoundKnobs(vm, clip.id, p.id, emptyMap(), curveRemovals, "effect-reset")
        }
        vm.endGesture("effect-reset")
    }

    PanelFrame(
        "Adjust",
        vm,
        height = (104 + 52 * knobs.size.coerceIn(1, 4)).dp,
        left = {
            Row(Modifier.clickable(onClick = ::reset).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyph(LucideIcons.RotateCcw, Palette.DockText, size = 18.dp)
                Spacer(Modifier.width(6.dp))
                Text("Reset", style = Type.Body.copy(color = Palette.DockText))
            }
        },
    ) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            if (knobs.isEmpty()) {
                Text("This effect has nothing to set", style = Type.Small, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
            knobs.forEach { knob ->
                key(knob.key) {
                    if (!knob.animate || knob.kind !in setOf("float", "int") || knob.max <= knob.min || knob.max >= 1e6) {
                        val editorParams = sampledPackageParameterValues(vm, clip, p.id, knob, params)
                        PackageParameterEditor(
                            parameter = knob,
                            params = editorParams,
                            gesturePrefix = "layer-effect-${p.id}",
                            onValue = { key, value, gesture -> setKnob(vm, clip.id, p.id, key, value, gesture) },
                            onBatch = { updates, removals, gesture ->
                                setCompoundKnobs(vm, clip.id, p.id, updates, removals, gesture)
                            },
                            onGestureStart = vm::beginGesture,
                            onGestureEnd = { gesture, cancelled ->
                                vm.endGesture(gesture, cancelled = cancelled)
                            },
                        )
                        CompoundParameterKeyControls(vm, clip, p.id, knob, editorParams)
                    } else {
                    val at = ((vm.playhead - clip.startUs).toDouble() / clip.durationUs.coerceAtLeast(1L)).coerceIn(0.0, 1.0)
                    val keyTrack = remember(clip.json, knob.key) {
                        val chain = vm.clipJson(clip.id)?.optJSONArray("videoEffects")
                        val link = (0 until (chain?.length() ?: 0))
                            .mapNotNull { chain?.optJSONObject(it) }
                            .firstOrNull { it.optString("id") == p.id }
                        val keys = link?.optJSONObject("keys")?.optJSONArray(knob.key)
                        (0 until (keys?.length() ?: 0)).mapNotNull { index ->
                            keys?.optJSONObject(index)?.let { key ->
                                val easeArray = key.optJSONArray("ease")
                                val ease = if (easeArray?.length() == 4) {
                                    (0 until 4).map { easeArray.optDouble(it) }
                                } else {
                                    listOf(0.0, 0.0, 1.0, 1.0)
                                }
                                EffectParameterKey(key.optDouble("at"), key.optDouble("value"), ease)
                            }
                        }.sortedBy { it.at }
                    }
                    val keyTolerance = 33_334.0 / clip.durationUs.coerceAtLeast(33_334L)
                    val currentKey = keyTrack.minByOrNull { abs(it.at - at) }
                        ?.takeIf { abs(it.at - at) <= keyTolerance }
                    val sampled by produceState(params.optDouble(knob.key, knob.default), clip.id, p.id, knob.key, vm.playhead, clip.json) {
                        value = vm.sampleEffectParameter(clip.id, p.id, knob.key, knob.default) ?: params.optDouble(knob.key, knob.default)
                    }
                    var held by remember { mutableStateOf<Float?>(null) }
                    val step = knob.step.takeIf { it > 0 } ?: 0.0
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(knob.label, style = Type.Small, modifier = Modifier.weight(1f))
                            Text(
                                if (currentKey != null) "◆ Key" else "◇ Key",
                                style = Type.Small.copy(color = if (currentKey != null) Palette.Accent else Palette.TextSecondary),
                                modifier = Modifier.clickable {
                                    if (currentKey != null) {
                                        vm.clearEffectKeyframe(clip.id, p.id, knob.key, currentKey.at)
                                    } else {
                                        vm.setEffectKeyframe(clip.id, p.id, knob.key, at, sampled)
                                    }
                                }.padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                            if (keyTrack.isNotEmpty()) {
                                Text(
                                    "Clear",
                                    style = Type.Small.copy(color = Palette.TextSecondary),
                                    modifier = Modifier.clickable {
                                        vm.clearEffectKeyframeTrack(clip.id, p.id, knob.key)
                                    }.padding(horizontal = 4.dp, vertical = 3.dp),
                                )
                            }
                        }
                        ValueSlider(
                            value = held ?: sampled.toFloat().coerceIn(knob.min.toFloat(), knob.max.toFloat()),
                            range = knob.min.toFloat()..knob.max.toFloat(),
                            label = { v -> (if (knob.kind == "int" || step >= 1.0) "${v.roundToInt()}" else "%.2f".format(v)) + knob.unit },
                            onChange = { v ->
                                val raw = if (knob.kind == "int") v.roundToInt().toDouble() else v.toDouble()
                                val snapped = if (step > 0) {
                                    (knob.min + kotlin.math.round((raw - knob.min) / step) * step).coerceIn(knob.min, knob.max)
                                } else raw
                                held = snapped.toFloat()
                                vm.setEffectParameter(clip.id, p.id, knob.key, snapped, "effect-${knob.key}")
                            },
                            onStart = { vm.beginGesture("effect-${knob.key}") },
                            onDone = {
                                held = null
                                vm.endGesture("effect-${knob.key}")
                            },
                            onCancel = {
                                held = null
                                vm.endGesture("effect-${knob.key}", cancelled = true)
                            },
                        )
                        if (keyTrack.isNotEmpty()) {
                            EffectParameterCurveGraph(
                                keys = keyTrack,
                                range = knob.min.toFloat()..knob.max.toFloat(),
                                playhead = at,
                                onPick = { keyAt, keyValue ->
                                    val existingEase = keyTrack.minByOrNull { abs(it.at - keyAt) }
                                        ?.takeIf { abs(it.at - keyAt) <= 0.002 }?.ease
                                    vm.setEffectKeyframe(
                                        clip.id, p.id, knob.key, keyAt, keyValue,
                                        existingEase ?: listOf(0.0, 0.0, 1.0, 1.0),
                                    )
                                },
                            )
                        }
                        if (currentKey != null) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Ease", style = Type.Tiny)
                                listOf(
                                    "Linear" to listOf(0.0, 0.0, 1.0, 1.0),
                                    "In" to listOf(0.42, 0.0, 1.0, 1.0),
                                    "Out" to listOf(0.0, 0.0, 0.58, 1.0),
                                    "In · Out" to listOf(0.42, 0.0, 0.58, 1.0),
                                ).forEach { (label, ease) ->
                                    Text(
                                        label,
                                        style = Type.Tiny.copy(
                                            color = if (currentKey.ease.zip(ease).all { (a, b) -> abs(a - b) < 0.005 }) Palette.Accent else Palette.TextSecondary,
                                        ),
                                        modifier = Modifier.clickable {
                                            vm.setEffectKeyframe(clip.id, p.id, knob.key, currentKey.at, currentKey.value, ease)
                                        }.padding(horizontal = 3.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            KeyframeEaseControls(
                                ease = currentKey.ease,
                                onChange = { points ->
                                    vm.setEffectKeyframe(
                                        clip.id, p.id, knob.key, currentKey.at, currentKey.value,
                                        points, "effect-ease-${knob.key}",
                                    )
                                },
                                onStart = { vm.beginGesture("effect-ease-${knob.key}") },
                                onDone = { vm.endGesture("effect-ease-${knob.key}") },
                                onCancel = { vm.endGesture("effect-ease-${knob.key}", cancelled = true) },
                            )
                        }
                    }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
