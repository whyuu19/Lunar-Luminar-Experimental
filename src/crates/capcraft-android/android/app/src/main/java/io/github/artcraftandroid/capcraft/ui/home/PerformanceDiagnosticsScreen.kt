package io.github.artcraftandroid.capcraft.ui.home

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.artcraftandroid.capcraft.LunarLuminarApplication
import io.github.artcraftandroid.capcraft.ui.Glyph
import io.github.artcraftandroid.capcraft.ui.LucideIcons
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import kotlinx.coroutines.delay

@Composable
fun PerformanceDiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val diagnostics = remember(context) { (context as LunarLuminarApplication).performanceDiagnostics }
    var snapshot by remember(diagnostics) { mutableStateOf(diagnostics.snapshot()) }

    fun refresh() {
        snapshot = diagnostics.snapshot()
    }

    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            refresh()
        }
    }

    Column(
        Modifier.fillMaxSize()
            .padding(horizontal = 18.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            Modifier.fillMaxWidth().height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.clickable(onClick = onBack).padding(8.dp)) {
                Glyph(LucideIcons.ChevronLeft, Palette.Text, size = 24.dp, description = "Back")
            }
            Text("Performance diagnostics", style = Type.BodyStrong)
        }

        Text("${snapshot.device} · Android API ${snapshot.androidApi}", style = Type.Small)
        Spacer(Modifier.height(18.dp))
        Section("Preview", snapshot.previewMetrics)
        Section("Device", snapshot.deviceMetrics)
        Section("Last export", snapshot.exportMetrics)
        Text(
            "Metrics are kept in memory for this app process only. Preview and playback activity, plus export progress, update the measurements. No project names, media paths or media content are collected.",
            style = Type.Small,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                val report = snapshot.report
                val clipboard = context.getSystemService(ClipboardManager::class.java)
                clipboard?.setPrimaryClip(ClipData.newPlainText("Lunar Luminar diagnostics", report))
            }) { Text("Copy report") }
            OutlinedButton(onClick = ::refresh) { Text("Refresh") }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun Section(title: String, values: List<Pair<String, String>>) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Text(title, style = Type.BodyStrong)
        Spacer(Modifier.height(8.dp))
        values.forEach { (label, value) ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, style = Type.Small, modifier = Modifier.weight(1f))
                Text(value, style = Type.Small, color = Palette.Text)
            }
        }
    }
}

