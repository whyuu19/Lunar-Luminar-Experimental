package io.github.artcraftandroid.capcraft.ui.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.artcraftandroid.capcraft.application.export.ExportCallbacks
import io.github.artcraftandroid.capcraft.application.export.ExportRunRequest
import io.github.artcraftandroid.capcraft.ui.Glyph
import io.github.artcraftandroid.capcraft.ui.LucideIcons
import io.github.artcraftandroid.capcraft.ui.Palette
import io.github.artcraftandroid.capcraft.ui.Type
import io.github.artcraftandroid.capcraft.ui.editor.EditorViewModel
import io.github.artcraftandroid.capcraft.ui.editor.exportKbps
import io.github.artcraftandroid.capcraft.ui.editor.exportResolutionOf
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface Stage {
    data class Running(val fraction: Float, val label: String = "Preparing export") : Stage
    data object Cancelling : Stage
    data object Publishing : Stage
    data object Cancelled : Stage
    data class Done(val output: PublishedOutput) : Stage
    data class Failed(val message: String) : Stage
}

private data class PublishedOutput(
    val uri: Uri,
    val fileName: String,
    val sizeBytes: Long,
    val location: String,
)

private fun stageLabel(stage: String): String = when (stage.lowercase()) {
    "preparing" -> "Preparing export"
    "rendering" -> "Rendering frames"
    "rendering in software" -> "Rendering on CPU"
    "mixing audio" -> "Mixing audio"
    "muxing" -> "Finalizing video"
    "encoding gif" -> "Encoding GIF frames"
    "publishing" -> "Saving to your gallery"
    else -> "Exporting"
}

/**
 * Exporting: the cover with the progress around it while the engine writes the file, then the
 * finished video saved to the phone's Movies folder, with sharing.
 */
@Composable
fun ExportScreen(vm: EditorViewModel, onClose: () -> Unit, onHome: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stage by remember { mutableStateOf<Stage>(Stage.Running(0f)) }
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    var cancelRequested by remember { mutableStateOf(false) }
    // a new try after a failure or cancellation starts the export again
    var attempt by remember { mutableIntStateOf(0) }
    // the notification an export in the background shows its progress in; asked for once
    val notify = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) {}

    val requestCancellation = {
        if (stage is Stage.Running) {
            cancelRequested = true
            stage = Stage.Cancelling
            runCatching { vm.cancelExport() }
        }
    }

    BackHandler {
        when (stage) {
            is Stage.Running -> requestCancellation()
            Stage.Cancelling, Stage.Publishing -> Unit
            else -> onClose()
        }
    }

    LaunchedEffect(attempt) {
        cancelRequested = false
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notify.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
        }
        val t = vm.timeline
        if (!vm.hasOpenSession || t == null) {
            stage = Stage.Failed("The editing session is no longer available.")
            return@LaunchedEffect
        }
        val res = exportResolutionOf(vm)
        val size = vm.exportOutputDimensions(t.width.toInt(), t.height.toInt(), res)
        if (vm.exportPhoto) {
            stage = Stage.Running(0f, "Rendering still photo")
            val at = vm.playhead.coerceIn(0, (t.durationUs - 1).coerceAtLeast(0))
            val picture = vm.renderExportStillFrame(at, size.width, size.height)
            cover = picture
            if (cancelRequested) {
                stage = Stage.Cancelled
                return@LaunchedEffect
            }
            val photoName = "CapCraft_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
            stage = Stage.Publishing
            val output = picture?.let { withContext(Dispatchers.IO) { publishPhoto(context, it, photoName) } }
            stage = output?.let { Stage.Done(it) } ?: Stage.Failed("The photo could not be saved. No partial gallery item was kept.")
            return@LaunchedEffect
        }

        cover = runCatching {
            val w = 360
            val h = (w * t.height.toFloat() / t.width.toFloat()).roundToInt() / 2 * 2
            vm.renderExportStillFrame(0L, w, h.coerceAtLeast(2))
        }.getOrNull()
        if (cancelRequested) {
            stage = Stage.Cancelled
            return@LaunchedEffect
        }

        val kbps = exportKbps(vm, size.width, size.height)
        val gif = vm.exportGif
        val name = "CapCraft_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + if (gif) ".gif" else ".mp4"
        val appContext = context.applicationContext
        val callbacks = object : ExportCallbacks {
            override fun onStage(stageName: String) {
                scope.launch(Dispatchers.Main) {
                    (stage as? Stage.Running)?.let { stage = it.copy(label = stageLabel(stageName)) }
                }
            }

            override fun onProgress(fraction: Float) {
                scope.launch(Dispatchers.Main) {
                    (stage as? Stage.Running)?.let {
                        stage = it.copy(fraction = fraction.coerceIn(0f, 1f))
                    }
                }
            }

            override fun onCompleted(outputPath: String) {
                scope.launch(Dispatchers.Main) {
                    stage = Stage.Publishing
                    val source = File(outputPath)
                    val published = withContext(Dispatchers.IO) {
                        if (gif) publishGif(appContext, source) else publish(appContext, source)
                    }
                    stage = published?.let { Stage.Done(it) }
                        ?: Stage.Failed("The export was rendered but could not be saved. The temporary file was kept for recovery.")
                    io.github.artcraftandroid.capcraft.engine.ExportService.finish(
                        appContext,
                        if (published != null) {
                            if (gif) "GIF saved to Pictures" else "Video saved to Movies"
                        } else {
                            "Export could not be saved"
                        },
                    )
                }
            }

            override fun onFailed(message: String, cancelled: Boolean) {
                scope.launch(Dispatchers.Main) {
                    stage = if (cancelled) Stage.Cancelled else Stage.Failed(message)
                }
            }
        }
        val request = ExportRunRequest(
            fileName = name,
            isGif = gif,
            resolution = res,
            framesPerSecond = vm.exportFps,
            bitrateKbps = kbps,
            gifSize = vm.gifSize,
            gifFramesPerSecond = vm.gifFps,
        )
        runCatching { vm.startExport(request, callbacks) }
            .onFailure { stage = Stage.Failed(it.message ?: "Export could not be started.") }
        if (cancelRequested && stage is Stage.Cancelling) {
            runCatching { vm.cancelExport() }
        }
    }

    // keep the screen on while exporting
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(stage is Stage.Running || stage is Stage.Cancelling || stage is Stage.Publishing) {
        view.keepScreenOn = stage is Stage.Running || stage is Stage.Cancelling || stage is Stage.Publishing
        onDispose { view.keepScreenOn = false }
    }

    // the page takes its colour from the video, deepening to black at the foot
    val tone = remember(cover) {
        cover?.let { c ->
            val one = android.graphics.Bitmap.createScaledBitmap(c, 1, 1, true).getPixel(0, 0)
            Color(android.graphics.Color.red(one) / 255f * 0.45f, android.graphics.Color.green(one) / 255f * 0.45f, android.graphics.Color.blue(one) / 255f * 0.45f)
        } ?: Color(0xFF1A1A1A)
    }
    Column(
        Modifier.fillMaxSize()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tone, Color(0xFF0D0D0D))))
            .statusBarsPadding().navigationBarsPadding()
            .clickable(enabled = false) {},
    ) {
        Row(Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clickable {
                when (stage) {
                    is Stage.Running -> requestCancellation()
                    Stage.Cancelling, Stage.Publishing -> Unit
                    else -> onClose()
                }
            }, contentAlignment = Alignment.Center) {
                Glyph(if (stage is Stage.Done) LucideIcons.ChevronLeft else LucideIcons.X, Palette.Text, size = 26.dp)
            }
            Spacer(Modifier.weight(1f))
            if (stage is Stage.Done) {
                Text("Done", style = Type.BodyStrong, modifier = Modifier.clickable(onClick = onHome).padding(12.dp))
            }
        }
        Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            val b = cover
            val t = vm.timeline
            val aspect = if (t != null && t.height > 0) t.width.toFloat() / t.height.toFloat() else 9f / 16f
            Box(
                Modifier.height(300.dp).aspectRatio(aspect.coerceIn(0.4f, 2.2f)).clip(RoundedCornerShape(10.dp)).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                val st = stage
                if (st is Stage.Done && !vm.exportGif && !vm.exportPhoto) {
                    // the finished video, playing quietly in place of the cover
                    androidx.compose.ui.viewinterop.AndroidView(
                        factory = { ctx ->
                            android.widget.VideoView(ctx).apply {
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    mp.setVolume(0f, 0f)
                                    start()
                                }
                                setVideoURI(st.output.uri)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (b != null) {
                    Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                if (stage is Stage.Running || stage is Stage.Cancelling || stage is Stage.Publishing) {
                    Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                        val fraction = (stage as? Stage.Running)?.fraction ?: 1f
                        Text(
                            when (stage) {
                                Stage.Cancelling -> "Cancelling…"
                                Stage.Publishing -> "Saving…"
                                else -> "${(fraction * 100).roundToInt()}%"
                            },
                            style = Type.Title.copy(fontSize = 30.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                        )
                    }
                    val fraction = (stage as? Stage.Running)?.fraction ?: 1f
                    Box(
                        Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction.coerceIn(0f, 1f)).height(3.dp).background(Palette.Accent),
                    )
                }
            }
            Spacer(Modifier.height(28.dp))
            when (val st = stage) {
                is Stage.Running -> {
                    Text(st.label, style = Type.BodyStrong.copy(fontSize = 15.sp))
                    Spacer(Modifier.height(8.dp))
                    Text("Export progress is also shown in your notification.", style = Type.Small.copy(textAlign = TextAlign.Center))
                }
                Stage.Cancelling -> {
                    Text("Cancelling export…", style = Type.BodyStrong.copy(fontSize = 16.sp))
                    Spacer(Modifier.height(8.dp))
                    Text("The current render or encode step will stop safely.", style = Type.Small.copy(textAlign = TextAlign.Center))
                }
                Stage.Publishing -> {
                    Text("Saving to your gallery…", style = Type.BodyStrong.copy(fontSize = 16.sp))
                    Spacer(Modifier.height(8.dp))
                    Text("The completed file is being copied and finalized.", style = Type.Small.copy(textAlign = TextAlign.Center))
                }
                Stage.Cancelled -> {
                    Text("Export cancelled", style = Type.Title)
                    Spacer(Modifier.height(8.dp))
                    Text("No output was added to your gallery.", style = Type.Small.copy(textAlign = TextAlign.Center))
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0x22FFFFFF)).clickable(onClick = onClose).padding(horizontal = 20.dp, vertical = 10.dp)) {
                            Text("Close", style = Type.BodyStrong)
                        }
                        Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Palette.Accent).clickable {
                            stage = Stage.Running(0f)
                            attempt++
                        }.padding(horizontal = 20.dp, vertical = 10.dp)) {
                            Text("Try again", style = Type.BodyStrong.copy(color = Color.White))
                        }
                    }
                }
                is Stage.Done -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Glyph(LucideIcons.CircleCheck, Palette.Accent, size = 20.dp)
                        Spacer(Modifier.width(6.dp))
                        Text("Saved successfully", style = Type.BodyStrong.copy(fontSize = 16.sp))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(st.output.fileName, style = Type.Small.copy(textAlign = TextAlign.Center))
                    Text("${formatFileSize(st.output.sizeBytes)} • ${st.output.location}", style = Type.Small.copy(color = Palette.TextSecondary, textAlign = TextAlign.Center))
                    Spacer(Modifier.height(26.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                        ShareTarget(LucideIcons.Share2, "Share") { share(context, st.output.uri) }
                        ShareTarget(LucideIcons.ExternalLink, "Open") { open(context, st.output.uri, vm.exportGif, vm.exportPhoto) }
                    }
                }
                is Stage.Failed -> {
                    Text("Export failed", style = Type.Title)
                    Spacer(Modifier.height(8.dp))
                    Text(st.message, style = Type.Small.copy(textAlign = TextAlign.Center), modifier = Modifier.padding(horizontal = 32.dp))
                    Spacer(Modifier.height(20.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp)).background(Palette.Accent).clickable {
                            stage = Stage.Running(0f)
                            attempt++
                        }.padding(horizontal = 24.dp, vertical = 10.dp),
                    ) { Text("Try again", style = Type.BodyStrong.copy(color = Color.White)) }
                }
            }
        }
        if (stage is Stage.Done) {
            Box(
                Modifier.padding(16.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x22FFFFFF)).clickable(onClick = onHome),
                contentAlignment = Alignment.Center,
            ) { Text("New project", style = Type.BodyStrong) }
        }
    }
}

/** One way to send the finished video on: a round button and its name under it. */
@Composable
private fun ShareTarget(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(26.dp)).background(Color(0x26FFFFFF)), contentAlignment = Alignment.Center) {
            Glyph(icon, Palette.Text, size = 22.dp)
        }
        Spacer(Modifier.height(6.dp))
        Text(label, style = Type.Small.copy(color = Palette.Text))
    }
}

/** Opens the saved file in whatever app the phone shows videos or pictures with. */
private fun open(context: Context, uri: Uri, gif: Boolean, photo: Boolean = false) {
    runCatching {
        context.startActivity(
            android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, if (photo) "image/jpeg" else if (gif) "image/gif" else "video/mp4")
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** Publishes a still atomically: failed copies remove the pending gallery row. */
private fun publishPhoto(context: Context, picture: Bitmap, name: String): PublishedOutput? = runCatching {
    val bytes = java.io.ByteArrayOutputStream().also { buffer ->
        check(picture.compress(Bitmap.CompressFormat.JPEG, 95, buffer)) { "Could not encode the photo." }
    }.toByteArray()
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/CapCraft")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
        ?: error("Could not create the gallery item.")
    try {
        resolver.openOutputStream(uri)?.use { it.write(bytes) } ?: error("Could not open the gallery item.")
        val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        check(resolver.update(uri, ready, null, null) > 0) { "Could not finalize the gallery item." }
        PublishedOutput(uri, name, bytes.size.toLong(), "Pictures/CapCraft")
    } catch (failure: Throwable) {
        resolver.delete(uri, null, null)
        throw failure
    }
}.getOrNull()

/** Copies a completed export and only removes the cache source after MediaStore finalizes it. */
private fun publishFile(context: Context, file: File, gif: Boolean): PublishedOutput? = runCatching {
    require(file.isFile && file.length() > 0L) { "The export file is missing or empty." }
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
        put(MediaStore.MediaColumns.MIME_TYPE, if (gif) "image/gif" else "video/mp4")
        put(
            MediaStore.MediaColumns.RELATIVE_PATH,
            (if (gif) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_MOVIES) + "/CapCraft",
        )
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val collection = if (gif) {
        MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    } else {
        MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }
    val uri = resolver.insert(collection, values) ?: error("Could not create the gallery item.")
    try {
        resolver.openOutputStream(uri)?.use { out ->
            file.inputStream().use { input -> input.copyTo(out, 1 shl 16) }
        } ?: error("Could not open the gallery item.")
        val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
        check(resolver.update(uri, ready, null, null) > 0) { "Could not finalize the gallery item." }
        val size = file.length()
        file.delete()
        PublishedOutput(uri, file.name, size, if (gif) "Pictures/CapCraft" else "Movies/CapCraft")
    } catch (failure: Throwable) {
        resolver.delete(uri, null, null)
        throw failure
    }
}.getOrNull()

private fun publishGif(context: Context, file: File): PublishedOutput? = publishFile(context, file, gif = true)
private fun publish(context: Context, file: File): PublishedOutput? = publishFile(context, file, gif = false)

private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.2f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1_024L -> "%.1f KB".format(bytes / 1_024.0)
    else -> "$bytes B"
}

private fun share(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = context.contentResolver.getType(uri) ?: "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, null))
}
