package io.github.artcraftandroid.capcraft

import android.app.Application
import android.content.ComponentCallbacks2
import android.system.Os
import io.github.artcraftandroid.capcraft.application.diagnostics.PerformanceDiagnosticsPort
import io.github.artcraftandroid.capcraft.application.editor.EditorWorkspaceServices
import io.github.artcraftandroid.capcraft.application.editor.EditorTimelineReadCoordinator
import io.github.artcraftandroid.capcraft.application.legacy.LegacyEditorCoordinator
import io.github.artcraftandroid.capcraft.application.legacy.LegacyPerformanceDiagnosticsAdapter
import io.github.artcraftandroid.capcraft.application.legacy.LegacyProjectLibraryAdapter
import io.github.artcraftandroid.capcraft.application.legacy.LegacyPreviewCoordinator
import io.github.artcraftandroid.capcraft.application.legacy.LegacyEditorTimelineReadCoordinator
import io.github.artcraftandroid.capcraft.application.legacy.LegacyThumbnailCoordinator
import io.github.artcraftandroid.capcraft.application.media.ThumbnailCoordinator
import io.github.artcraftandroid.capcraft.application.projects.ProjectLibraryPort
import io.github.artcraftandroid.capcraft.application.preview.PreviewCoordinator
import io.github.artcraftandroid.capcraft.core.MobileSession
import io.github.artcraftandroid.capcraft.core.init
import io.github.artcraftandroid.capcraft.core.trimMemory
import io.github.artcraftandroid.capcraft.ui.editor.Thumbs
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * The configured Android application and composition root.
 *
 * It retains the native engine startup contract required by MainActivity while also exposing
 * application-facing services for the gradual EditorCoordinator migration. UI code should receive
 * the ports created here rather than constructing LegacyEditorCoordinator or holding MobileSession.
 */
open class CapCraftApplication : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The engine, started once per process on a background thread. */
    val engine: Deferred<Result<Unit>> by lazy {
        scope.async {
            runCatching {
                // Rust's temporary folder and home on Android are not the app's own: point them at
                // it before the library first reads them.
                Os.setenv("TMPDIR", cacheDir.absolutePath, true)
                Os.setenv("HOME", filesDir.absolutePath, true)
                File(cacheDir, "exports").mkdirs()
                init(filesDir.absolutePath, cacheDir.absolutePath)
                NativeContext.start(this@CapCraftApplication)
                engineLoaded = true
            }
        }
    }

    @Volatile
    private var engineLoaded = false

    /**
     * Selects transitional adapters in one place while preserving the active application class.
     *
     * [borrowedSessionProvider] is used only by the still-active legacy ViewModel during migration:
     * it lets typed coordinator mutations share that exact session instead of opening a second
     * session for the same project. The ViewModel remains responsible for destroying a borrowed
     * session until the full application-owned lifecycle cutover is complete.
     */
    fun createEditorWorkspace(
        projectPath: String,
        borrowedSessionProvider: (() -> MobileSession?)? = null,
    ): EditorWorkspaceServices {
        val legacy = LegacyEditorCoordinator(projectPath, this, borrowedSessionProvider)
        return EditorWorkspaceServices(
            editor = legacy,
            preview = legacy.createPreviewCoordinator(this),
            export = legacy.createExportCoordinator(this),
        )
    }

    /**
     * Creates the preview port for an already-owned editor session.
     *
     * The provider is deliberately borrowed: this factory does not open or own another project
     * session. It allows the active legacy editor to migrate preview rendering without creating a
     * second MobileSession for the same project.
     */
    fun createPreviewCoordinator(sessionProvider: () -> MobileSession?): PreviewCoordinator =
        LegacyPreviewCoordinator(this, sessionProvider)

    /** Read-only timeline query adapter borrowing the active editor session. */
    fun createEditorTimelineReadCoordinator(
        sessionProvider: () -> MobileSession?,
    ): EditorTimelineReadCoordinator = LegacyEditorTimelineReadCoordinator(sessionProvider)

    /** Application-scoped diagnostics read port; UI never touches engine metrics directly. */
    val performanceDiagnostics: PerformanceDiagnosticsPort by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LegacyPerformanceDiagnosticsAdapter(this)
    }

    /** Application-scoped project-library read/write port. */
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

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN && engineLoaded) {
            scope.launch { runCatching { trimMemory() } }
        }
    }
}
