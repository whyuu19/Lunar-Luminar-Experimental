package io.github.artcraftandroid.capcraft.engine

import android.graphics.PixelFormat
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/**
 * JNI entry points for the native preview-surface lifetime.
 *
 * The Rust owner thread receives an acquired ANativeWindow reference, tries a
 * surface-compatible Vulkan then GLES device, and serializes resize/destroy.
 * The Bitmap preview remains visible until the owner reports a successful GPU presentation.
 */
object NativePreviewSurface {
    @Volatile private var activeGeneration: Long = 0L

    fun currentGeneration(): Long = activeGeneration
    fun isGpuPresenting(): Boolean = rendererState() == 4
    @JvmStatic
    private external fun surfaceCreated(surface: Surface, width: Int, height: Int): Long

    @JvmStatic
    private external fun surfaceChanged(generation: Long, width: Int, height: Int)

    @JvmStatic
    private external fun surfaceDestroyed(generation: Long)

    @JvmStatic
    private external fun rendererState(): Int

    fun created(surface: Surface, width: Int, height: Int): Long =
        surfaceCreated(surface, width, height).also { activeGeneration = it }

    fun changed(generation: Long, width: Int, height: Int) {
        if (generation != 0L) surfaceChanged(generation, width, height)
    }

    fun destroyed(generation: Long) {
        if (generation != 0L) surfaceDestroyed(generation)
        if (activeGeneration == generation) activeGeneration = 0L
    }

    /** GPU-ready means the native surface/device exists; frames are not scheduled yet. */
    fun rendererStateLabel(): String = when (rendererState()) {
        1 -> "GPU initializing · Bitmap preview remains active"
        2 -> "GPU surface ready · Bitmap preview still active"
        3 -> "GPU fallback · Bitmap preview active"
        4 -> "GPU presenting frames · Bitmap overlay path retained"
        else -> "CPU fallback · Bitmap preview active"
    }
}

/**
 * Keeps an Android-owned SurfaceView alive inside the Compose preview region.
 * The current RGBA/Bitmap preview remains drawn by Compose above this host.
 * The native owner now bootstraps the surface-compatible GPU device, but does
 * not present editor frames until the frame scheduler is connected.
 */
@Composable
fun AndroidPreviewSurfaceHost(modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceView(context).apply {
                holder.setFormat(PixelFormat.TRANSLUCENT)
                holder.addCallback(object : SurfaceHolder.Callback {
                    private var generation = 0L

                    override fun surfaceCreated(holder: SurfaceHolder) {
                        val frame = holder.surfaceFrame
                        generation = NativePreviewSurface.created(
                            holder.surface,
                            frame.width().coerceAtLeast(1),
                            frame.height().coerceAtLeast(1),
                        )
                    }

                    override fun surfaceChanged(
                        holder: SurfaceHolder,
                        format: Int,
                        width: Int,
                        height: Int,
                    ) {
                        NativePreviewSurface.changed(generation, width, height)
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        NativePreviewSurface.destroyed(generation)
                        generation = 0L
                    }
                })
            }
        },
    )
}
