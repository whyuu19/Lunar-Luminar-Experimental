package io.github.artcraftandroid.capcraft

import android.app.Application
import io.github.artcraftandroid.capcraft.application.diagnostics.PerformanceDiagnosticsPort
import io.github.artcraftandroid.capcraft.application.legacy.LegacyPerformanceDiagnosticsAdapter
import io.github.artcraftandroid.capcraft.application.media.ThumbnailCoordinator
import io.github.artcraftandroid.capcraft.application.legacy.LegacyThumbnailCoordinator
import io.github.artcraftandroid.capcraft.ui.editor.Thumbs
import io.github.artcraftandroid.capcraft.application.legacy.LegacyProjectLibraryAdapter
import io.github.artcraftandroid.capcraft.application.projects.ProjectLibraryPort

/**
 * Application shell.
 *
 * The legacy native engine bootstrap was intentionally removed.
 * The replacement media engine will be introduced as a separate architecture.
 */
class LunarLuminarApplication : Application() {
    /** Application-scoped diagnostics read port; UI never touches engine metrics directly. */
    val performanceDiagnostics: PerformanceDiagnosticsPort by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LegacyPerformanceDiagnosticsAdapter(this)
    }

    /** Application-scoped project-library boundary; replace the adapter as the new engine lands. */
    val projectLibrary: ProjectLibraryPort by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LegacyProjectLibraryAdapter()
    }

    /** Media derivative boundary shared by timeline thumbnails and waveforms. */
    val thumbnailCoordinator: ThumbnailCoordinator by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LegacyThumbnailCoordinator()
    }

    override fun onCreate() {
        super.onCreate()
        Thumbs.configure(thumbnailCoordinator)
    }
}
