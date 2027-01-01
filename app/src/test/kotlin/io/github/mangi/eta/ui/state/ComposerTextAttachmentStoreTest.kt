package io.github.mangi.eta.ui.state

import android.app.Application
import io.github.mangi.eta.agent.terminal.TerminalPrivateStorage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ComposerTextAttachmentStoreTest {
    @Test
    fun convertedDraftIsSavedInVisibleSharedWorkspaceWithUniqueNames() {
        val context = RuntimeEnvironment.getApplication()
        val workspace = TerminalPrivateStorage.workspace(context.filesDir)
        val text = "长文本内容\n".repeat(300)
        val timestamp = System.currentTimeMillis()

        val first = ComposerTextAttachmentStore.save(context.filesDir, text, timestamp)
        val second = ComposerTextAttachmentStore.save(context.filesDir, text, timestamp)

        assertTrue(first.canonicalPath.startsWith(workspace.canonicalPath + File.separator))
        assertEquals(text, first.readText(Charsets.UTF_8))
        assertNotEquals(first.canonicalPath, second.canonicalPath)
        first.delete()
        second.delete()
    }

    @Test
    fun convertedDraftRejectsEmptyAndOversizedContents() {
        val context = RuntimeEnvironment.getApplication()

        assertEquals(
            "COMPOSER_TEXT_EMPTY",
            runCatching { ComposerTextAttachmentStore.save(context.filesDir, "  ") }
                .exceptionOrNull()?.message,
        )
        assertEquals(
            "COMPOSER_TEXT_TOO_LARGE",
            runCatching {
                ComposerTextAttachmentStore.save(
                    context.filesDir,
                    "x".repeat(ComposerTextAttachmentStore.MAX_UTF8_BYTES + 1),
                )
            }.exceptionOrNull()?.message,
        )
    }
}
