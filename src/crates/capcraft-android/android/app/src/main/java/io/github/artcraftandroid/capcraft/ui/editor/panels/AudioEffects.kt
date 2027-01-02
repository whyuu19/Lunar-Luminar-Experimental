package io.github.artcraftandroid.capcraft.ui.editor.panels

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.capcraft.ui.Glyph
import io.github.artcraftandroid.capcraft.ui.LucideIcons
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import io.github.artcraftandroid.capcraft.ui.editor.EditorViewModel
import org.json.JSONArray
import org.json.JSONObject

/** The cleaning packages, which are switches in Volume rather than effects here. */
private val CLEANING = setOf("concat.denoise", "concat.enhance-voice", "concat.loudness")

/**
 * Audio effects as the reference lays them out: its two tabs in the bar (voice filters, which colour
 * the sound, and voice characters, which change who seems to speak), a search, and a grid of small
 * named tiles seven across, Original first. A tap puts the effect on the clip's sound in place of
 * the one it had; Original takes it off.
 */
@Composable
fun AudioEffectsPanel(vm: EditorViewModel) {
    val clip = vm.selectedClip ?: run { vm.panel = null; return }
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val catalogue = rememberPackages(vm, "audio")
    val all = catalogue.filter { it.id !in CLEANING }
    val ids = remember(all) { all.map { it.id }.toSet() }
    val knownIds = remember(catalogue) { catalogue.map { it.id }.toSet() }
    val shown = all.filter { p ->
        if (query.isNotBlank()) p.name.contains(query.trim(), ignoreCase = true)
        else if (tab == 0) p.category != "Voice" else p.category == "Voice"
    }
    val chain = remember(clip.json) { vm.clipJson(clip.id)?.optJSONArray("filters") ?: JSONArray() }
    val unavailablePackageIds = remember(clip.id, clip.json, knownIds) {
        (0 until chain.length())
            .mapNotNull { chain.optJSONObject(it)?.optString("id")?.takeIf { it.isNotBlank() } }
            .filterNot { it in knownIds }
            .distinct()
    }
    val currentLink = (0 until chain.length()).map { chain.getJSONObject(it) }
        .firstOrNull { it.optString("id") in ids }
    val current = currentLink?.optString("id")
    val currentEnabled = currentLink?.optBoolean("enabled", true) ?: true

    fun apply(id: String?) {
        val old = vm.clipJson(clip.id)?.optJSONArray("filters") ?: JSONArray()
        val next = JSONArray()
        for (i in 0 until old.length()) {
            val link = old.getJSONObject(i)
            if (link.optString("id") !in ids) next.put(link)
        }
        if (id != null) next.put(JSONObject().put("id", id).put("params", JSONObject()))
        vm.patch(clip.id, JSONObject().put("filters", next))
    }

    PanelFrame("Audio effects", vm, tall = true, titleOnTop = true, header = {
        Row(Modifier.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("Voice filters", "Voice characters").forEachIndexed { i, name ->
                val on = i == tab && query.isBlank()
                androidx.compose.foundation.layout.Column(
                    Modifier.clickable {
                        tab = i
                        query = ""
                        searching = false
                    }.padding(horizontal = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        name,
                        style = Type.Body.copy(
                            fontSize = 15.sp,
                            color = if (on) Palette.Text else Palette.TextSecondary,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
                    )
                    Box(Modifier.size(28.dp, 2.dp).background(if (on) Palette.Accent else Color.Transparent))
                }
            }
        }
    }) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (searching) {
                Box(Modifier.weight(1f)) { SearchField(query, { query = it }, "Search audio effects", autoFocus = true) }
                Text(
                    "Cancel",
                    style = Type.Body.copy(color = Palette.DockText),
                    modifier = Modifier.clickable { query = ""; searching = false }.padding(horizontal = 10.dp, vertical = 8.dp),
                )
            } else {
                Box(Modifier.size(32.dp).clickable { searching = true }, contentAlignment = Alignment.Center) {
                    Glyph(LucideIcons.Search, Palette.DockText, size = 18.dp, description = "Search audio effects")
                }
                Box(Modifier.padding(horizontal = 10.dp).size(1.dp, 18.dp).background(Color(0xFF444444)))
                Text("All", style = Type.BodyStrong.copy(color = Palette.Text, fontSize = 15.sp))
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(7),
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (query.isBlank()) {
                item { SoundTile("Original", current == null, bold = true) { apply(null) } }
            }
            items(shown.size) { i ->
                val p = shown[i]
                SoundTile(p.name, current == p.id) { apply(p.id) }
            }
        }
        if (unavailablePackageIds.isNotEmpty()) {
            val shownIds = unavailablePackageIds.take(2).joinToString(", ")
            val remainder = unavailablePackageIds.size - minOf(2, unavailablePackageIds.size)
            Text(
                "Unavailable audio package links: $shownIds${if (remainder > 0) " +$remainder" else ""}. Project references are preserved, but these packages cannot be adjusted here.",
                style = Type.Small.copy(color = Palette.TextSecondary),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
        if (current != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Enabled", style = Type.Body.copy(color = Palette.DockText))
                Spacer(Modifier.weight(1f))
                Switch(
                    checked = currentEnabled,
                    onCheckedChange = { nextEnabled ->
                        val source = vm.clipJson(clip.id)?.optJSONArray("filters") ?: return@Switch
                        val updated = JSONArray()
                        for (index in 0 until source.length()) {
                            val link = JSONObject(source.getJSONObject(index).toString())
                            if (link.optString("id") == current) link.put("enabled", nextEnabled)
                            updated.put(link)
                        }
                        vm.patch(clip.id, JSONObject().put("filters", updated))
                    },
                )
            }
            val selectedPackage = all.firstOrNull { it.id == current }
            val parameterObject = currentLink?.optJSONObject("params") ?: JSONObject()
            if (selectedPackage != null && selectedPackage.params.isNotEmpty()) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 230.dp).verticalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(selectedPackage.name + " · Settings", style = Type.BodyStrong, modifier = Modifier.padding(horizontal = 14.dp))
                    selectedPackage.params.forEach { parameter ->
                        androidx.compose.runtime.key(parameter.key) {
                            PackageParameterEditor(
                                parameter = parameter,
                                params = parameterObject,
                                gesturePrefix = "audio-${selectedPackage.id}",
                                onValue = { key, value, gesture ->
                                    updateAudioParameters(vm, clip.id, selectedPackage.id, mapOf(key to value), emptySet(), gesture)
                                },
                                onBatch = { updates, removals, gesture ->
                                    updateAudioParameters(vm, clip.id, selectedPackage.id, updates, removals, gesture)
                                },
                                onGestureStart = vm::beginGesture,
                                onGestureEnd = { gesture, cancelled ->
                                    vm.endGesture(gesture, cancelled = cancelled)
                                },
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** Writes one audio package's static parameter values through the typed clip-property mutation. */
internal fun updateAudioParameters(
    vm: EditorViewModel,
    clipId: String,
    pkg: String,
    updates: Map<String, Double>,
    removals: Set<String>,
    gesture: String,
) {
    if (updates.isEmpty() && removals.isEmpty()) return
    val source = vm.clipJson(clipId)?.optJSONArray("filters") ?: return
    val next = JSONArray()
    var found = false
    for (index in 0 until source.length()) {
        val link = JSONObject(source.getJSONObject(index).toString())
        if (link.optString("id") == pkg) {
            val params = JSONObject(link.optJSONObject("params")?.toString() ?: "{}")
            removals.forEach(params::remove)
            updates.forEach { (key, value) -> if (value.isFinite()) params.put(key, value) }
            link.put("params", params)
            found = true
        }
        next.put(link)
    }
    if (found) vm.patch(clipId, JSONObject().put("filters", next), gesture)
}

/** A small dark tile with the effect's name on it, ringed white when chosen. */
@Composable
private fun SoundTile(name: String, selected: Boolean, bold: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Color(0xFF3A3A3A))
            .then(if (selected) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name,
            style = Type.Small.copy(
                color = Palette.Text,
                fontSize = if (name.length > 10) 9.sp else 11.sp,
                lineHeight = 12.sp,
                fontWeight = if (bold || selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}
