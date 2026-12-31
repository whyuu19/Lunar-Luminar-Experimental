package io.github.artcraftandroid.capcraft

import android.app.Application
import io.github.artcraftandroid.capcraft.application.legacy.LegacyProjectLibraryAdapter
import io.github.artcraftandroid.capcraft.application.projects.ProjectLibraryPort

/**
 * Application shell.
 *
 * The legacy native engine bootstrap was intentionally removed.
 * The replacement media engine will be introduced as a separate architecture.
 */
class LunarLuminarApplication : Application() {
    /** Application-scoped project-library boundary; replace the adapter as the new engine lands. */
    val projectLibrary: ProjectLibraryPort by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LegacyProjectLibraryAdapter()
    }
}
