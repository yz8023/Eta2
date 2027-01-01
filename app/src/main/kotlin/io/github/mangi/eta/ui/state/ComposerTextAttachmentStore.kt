package io.github.mangi.eta.ui.state

import io.github.mangi.eta.agent.terminal.TerminalPrivateStorage
import java.io.File
import java.io.IOException

/** Persists deliberately converted long composer drafts in the visible Eta shared workspace. */
internal object ComposerTextAttachmentStore {
    const val OFFER_THRESHOLD_CHARS = 1_600
    const val MAX_UTF8_BYTES = 4 * 1024 * 1024

    fun save(filesDir: File, text: String, timestamp: Long = System.currentTimeMillis()): File {
        require(text.isNotBlank()) { "COMPOSER_TEXT_EMPTY" }
        val bytes = text.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_UTF8_BYTES) { "COMPOSER_TEXT_TOO_LARGE" }

        val directory = File(TerminalPrivateStorage.workspace(filesDir), "attachments").canonicalFile
        if (!directory.mkdirs() && !directory.isDirectory) {
            throw IOException("COMPOSER_ATTACHMENT_DIRECTORY_UNAVAILABLE")
        }
        val root = TerminalPrivateStorage.workspace(filesDir).canonicalFile
        require(directory.toPath().startsWith(root.toPath())) { "COMPOSER_ATTACHMENT_PATH_INVALID" }
        val destination = File.createTempFile("pasted-$timestamp-", ".txt", directory)
        var completed = false
        try {
            destination.outputStream().buffered().use { it.write(bytes) }
            check(destination.length() == bytes.size.toLong()) { "COMPOSER_ATTACHMENT_WRITE_INCOMPLETE" }
            completed = true
        } finally {
            if (!completed) destination.delete()
        }
        return destination
    }
}
