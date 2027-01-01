package io.github.mangi.eta.ui.state

import android.app.Application
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WorkspaceDirectoryRegistryTest {
    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun clearRegistry() {
        context.getSharedPreferences("eta_workspace_registry", 0).edit().clear().commit()
    }

    @Test
    fun registeringSamePathUpdatesItsLabelAndRemovalLeavesFilesUntouched() {
        val directory = File(context.cacheDir, "workspace-bookmark-${System.nanoTime()}")
            .apply { mkdirs() }
        val payload = File(directory, "keep.txt").apply { writeText("preserve") }
        try {
            val first = WorkspaceDirectoryRegistry.add(
                context = context,
                name = "Source",
                path = directory.path,
                group = "Project",
            )
            val updated = WorkspaceDirectoryRegistry.add(
                context = context,
                name = "Source v2",
                path = directory.path,
                group = "Imported",
            )

            assertEquals(first.id, updated.id)
            assertEquals(1, WorkspaceDirectoryRegistry.list(context).size)
            assertEquals("Source v2", WorkspaceDirectoryRegistry.list(context).single().name)
            assertTrue(WorkspaceDirectoryRegistry.remove(context, updated.id))
            assertTrue(payload.isFile)
            assertEquals("preserve", payload.readText())
            assertFalse(WorkspaceDirectoryRegistry.remove(context, updated.id))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun locationsRejectFilesystemRootAndKeepPinnedEntriesBeforeRecentEntries() {
        val newer = File(context.cacheDir, "workspace-new-${System.nanoTime()}").apply { mkdirs() }
        val older = File(context.cacheDir, "workspace-old-${System.nanoTime()}").apply { mkdirs() }
        try {
            val oldEntry = WorkspaceDirectoryRegistry.add(context, "Older", older.path)
            val newEntry = WorkspaceDirectoryRegistry.add(context, "Newer", newer.path)
            WorkspaceDirectoryRegistry.markOpened(context, oldEntry.id, now = 2)
            WorkspaceDirectoryRegistry.markOpened(context, newEntry.id, now = 1)

            assertEquals(listOf("Older", "Newer"), WorkspaceDirectoryRegistry.list(context).map { it.name })
            assertEquals(
                "WORKSPACE_LOCATION_PATH_INVALID",
                runCatching {
                    WorkspaceDirectoryRegistry.add(context, "Root", File.separator)
                }.exceptionOrNull()?.message,
            )
        } finally {
            older.deleteRecursively()
            newer.deleteRecursively()
        }
    }
}
