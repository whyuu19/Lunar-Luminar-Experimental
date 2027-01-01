package io.github.artcraftandroid.capcraft.ui.editor.panels

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.application.legacy.Cell
import io.github.artcraftandroid.capcraft.application.legacy.collageLayouts
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.editor.EditorViewModel

/** Layout: the collage's layouts for as many pictures as it has, the chosen one lit; a tap lays them out so. */
@Composable
fun CollagePanel(vm: EditorViewModel) {
    val kept = remember(vm.timeline?.revision) { vm.collagePresentation() }
    if (kept == null) {
        vm.panel = null
        return
    }
    val layouts = collageLayouts(kept.ids.size)
    PanelFrame("Layout", vm, height = 150.dp) {
        LazyRow(Modifier.fillMaxWidth().padding(top = 22.dp), contentPadding = PaddingValues(horizontal = 10.dp)) {
            items(layouts.size) { i ->
                LayoutTile(layouts[i], i == kept.layout) {
                    vm.setCollageLayout(i)
                }
            }
        }
    }
}

/** A layout drawn as its cells: outlined, and filled and cyan-edged when chosen. */
@Composable
private fun LayoutTile(cells: List<Cell>, selected: Boolean, onClick: () -> Unit) {
    Canvas(Modifier.padding(horizontal = 9.dp).size(48.dp).clickable(onClick = onClick)) {
        val gap = 1.5.dp.toPx()
        val edge = if (selected) Palette.Accent else Color(0xFFDDDDDD)
        cells.forEach { c ->
            val at = Offset(c.x * size.width + gap / 2, c.y * size.height + gap / 2)
            val box = Size(c.w * size.width - gap, c.h * size.height - gap)
            if (selected) drawRect(Color(0xFF2E5552), at, box)
            drawRect(edge, at, box, style = Stroke(1.5.dp.toPx()))
        }
    }
}
