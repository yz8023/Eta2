package io.github.mangi.eta.ui.state

import android.content.Context
import android.net.Uri
import io.github.mangi.eta.agent.device.AgentFileReferenceGateway
import io.github.mangi.eta.agent.device.RootAccess
import io.github.mangi.eta.agent.terminal.files.FileToolBackend
import io.github.mangi.eta.agent.terminal.files.FileToolKind
import io.github.mangi.eta.agent.terminal.files.LocalFileToolBackend
import io.github.mangi.eta.agent.terminal.files.ShellFileToolBackend
import io.github.mangi.eta.agent.terminal.ShellProcessSupervisor
import io.github.mangi.eta.agent.terminal.TerminalPrivateStorage
import io.github.mangi.eta.agent.terminal.runOneShotShell
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class WorkspaceEntry(val path: String, val name: String, val directory: Boolean, val size: Long)

internal data class WorkspaceFilePreview(
    val text: String?,
    val sizeBytes: Long,
    val truncated: Boolean,
)

internal class WorkspaceFileStore(
    context: Context,
    rootPath: String? = null,
    private val createRootIfMissing: Boolean = rootPath == null,
    private val backendFor: (File) -> FileToolBackend = ::workspaceBackend,
) {
    private val appContext = context.applicationContext
    private val root = (rootPath?.let(::File) ?: TerminalPrivateStorage.workspace(appContext.filesDir))
        .absoluteFile
    val rootPath: String get() = root.absolutePath

    suspend fun list(path: String): List<WorkspaceEntry> = withContext(Dispatchers.IO) {
        if (createRootIfMissing && !root.mkdirs() && !root.isDirectory) {
            throw IOException("WORKSPACE_DIRECTORY_UNAVAILABLE")
        }
        val backend = backendFor(root)
        val resolvedRoot = resolveRoot(backend)
        val directory = resolve(backend, path, resolvedRoot)
        val entries = mutableListOf<WorkspaceEntry>()
        var offset = 0
        var revision: String? = null
        do {
            ensureActive()
            val page = backend.list(directory, offset, 200, revision)
            revision = page.revision
            page.entries.forEach { entry ->
                val target = if (entry.kind == FileToolKind.SYMLINK) backend.stat(backend.resolve(entry.path)) else entry
                if (File(target.path).toPath().startsWith(File(resolvedRoot).toPath()) &&
                    target.kind in setOf(FileToolKind.FILE, FileToolKind.DIRECTORY)
                ) {
                    entries += WorkspaceEntry(File(entry.path).relativeTo(File(resolvedRoot)).path, entry.name,
                        target.kind == FileToolKind.DIRECTORY, target.sizeBytes)
                }
            }
            if (!page.hasMore) break
            check(page.nextOffset > offset) { "WORKSPACE_INVALID_PAGE" }
            offset = page.nextOffset
        } while (true)
        entries.sortedWith(compareByDescending<WorkspaceEntry> { it.directory }.thenBy { it.name.lowercase() })
    }

    suspend fun importFile(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        AgentFileReferenceGateway.importDocumentUri(appContext, uri) is AgentFileReferenceGateway.Resolution.Success
    }

    suspend fun exportFile(path: String, destination: Uri) = withContext(Dispatchers.IO) {
        val backend = backendFor(root)
        val source = resolve(backend, path, resolveRoot(backend))
        val stat = backend.stat(source)
        check(stat.kind == FileToolKind.FILE) { "WORKSPACE_NOT_FILE" }
        val output = appContext.contentResolver.openOutputStream(destination, "wt")
            ?: throw java.io.IOException("EXPORT_UNAVAILABLE")
        output.use {
            val file = File(source)
            if (file.canRead()) {
                file.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            } else {
                var offset = 0L
                while (offset < stat.sizeBytes) {
                    ensureActive()
                    val bytes = backend.readBytes(source, offset, 16 * 1024)
                    check(bytes.isNotEmpty()) { "WORKSPACE_FILE_CHANGED" }
                    output.write(bytes)
                    offset += bytes.size
                }
            }
        }
    }

    suspend fun previewFile(path: String): WorkspaceFilePreview = withContext(Dispatchers.IO) {
        val backend = backendFor(root)
        val source = resolve(backend, path, resolveRoot(backend))
        val stat = backend.stat(source)
        check(stat.kind == FileToolKind.FILE) { "WORKSPACE_NOT_FILE" }

        val byteLimit = minOf(stat.sizeBytes, PREVIEW_MAX_BYTES.toLong()).toInt()
        val output = ByteArrayOutputStream(byteLimit)
        var offset = 0L
        while (offset < byteLimit) {
            ensureActive()
            val requested = minOf(PREVIEW_CHUNK_BYTES.toLong(), byteLimit - offset).toInt()
            val chunk = backend.readBytes(source, offset, requested)
            if (chunk.isEmpty()) break
            output.write(chunk)
            offset += chunk.size
        }
        val bytes = output.toByteArray()
        WorkspaceFilePreview(
            text = decodeTextPreview(bytes, truncated = stat.sizeBytes > bytes.size),
            sizeBytes = stat.sizeBytes,
            truncated = stat.sizeBytes > bytes.size,
        )
    }

    /**
     * Return the original app-readable file when possible. Root-created files may be unreadable
     * to Eta's UID; materialize only those into a cache copy for FileProvider.
     */
    suspend fun fileForExternalOpen(path: String): File = withContext(Dispatchers.IO) {
        val backend = backendFor(root)
        val source = resolve(backend, path, resolveRoot(backend))
        val stat = backend.stat(source)
        check(stat.kind == FileToolKind.FILE) { "WORKSPACE_NOT_FILE" }
        val sourceFile = File(source)
        if (sourceFile.isFile && sourceFile.canRead()) return@withContext sourceFile

        val cacheDirectory = File(appContext.cacheDir, EXTERNAL_OPEN_CACHE_DIRECTORY)
        if (!cacheDirectory.mkdirs() && !cacheDirectory.isDirectory) {
            throw IOException("WORKSPACE_OPEN_CACHE_UNAVAILABLE")
        }
        pruneExternalOpenCache(cacheDirectory)
        if (cacheDirectory.usableSpace < stat.sizeBytes + CACHE_SPACE_RESERVE_BYTES) {
            throw IOException("WORKSPACE_OPEN_CACHE_FULL")
        }
        val suffix = sourceFile.name
            .substringAfterLast('.', "")
            .takeIf { it.matches(Regex("[A-Za-z0-9]{1,12}")) }
            ?.let { ".$it" }
            ?: ".bin"
        val safeBaseName = sourceFile.name
            .substringBeforeLast('.', sourceFile.name)
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(48)
            .ifBlank { "file" }
        val destination = File.createTempFile("eta-$safeBaseName-", suffix, cacheDirectory)
        var completed = false
        try {
            destination.outputStream().buffered().use { output ->
                var offset = 0L
                while (offset < stat.sizeBytes) {
                    ensureActive()
                    val requested = minOf(COPY_CHUNK_BYTES.toLong(), stat.sizeBytes - offset).toInt()
                    val bytes = backend.readBytes(source, offset, requested)
                    check(bytes.isNotEmpty()) { "WORKSPACE_FILE_CHANGED" }
                    output.write(bytes)
                    offset += bytes.size
                }
                check(offset == stat.sizeBytes) { "WORKSPACE_FILE_CHANGED" }
            }
            check(backend.stat(source).revision == stat.revision) { "WORKSPACE_FILE_CHANGED" }
            completed = true
            destination
        } finally {
            if (!completed) destination.delete()
        }
    }

    private fun resolveRoot(backend: FileToolBackend): String =
        backend.resolve(root.absolutePath).also {
            require(File(it).isAbsolute) { "WORKSPACE_ROOT_INVALID" }
        }

    private fun resolve(backend: FileToolBackend, path: String, resolvedRoot: String): String {
        val target = backend.resolve(
            if (path.isBlank()) resolvedRoot else if (File(path).isAbsolute) path else File(resolvedRoot, path).path,
        )
        require(File(target).toPath().startsWith(File(resolvedRoot).toPath())) {
            "WORKSPACE_PATH_OUTSIDE_ROOT"
        }
        return target
    }

    private fun decodeTextPreview(bytes: ByteArray, truncated: Boolean): String? {
        if (bytes.any { it == 0.toByte() }) return null
        val lastCandidateEnd = if (truncated) (bytes.size - 3).coerceAtLeast(0) else bytes.size
        for (end in bytes.size downTo lastCandidateEnd) {
            val text = runCatching {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, 0, end))
                    .toString()
            }.getOrNull() ?: continue
            val controlCharacters = text.count {
                it.isISOControl() && it != '\n' && it != '\r' && it != '\t'
            }
            if (text.isEmpty() || controlCharacters.toDouble() / text.length <= 0.01) return text
        }
        return null
    }

    private fun pruneExternalOpenCache(directory: File) {
        val expiry = System.currentTimeMillis() - EXTERNAL_OPEN_CACHE_TTL_MS
        directory.listFiles().orEmpty().forEach { file ->
            if (file.isFile && file.lastModified() < expiry) file.delete()
        }
    }

    private companion object {
        const val PREVIEW_MAX_BYTES = 128 * 1024
        const val PREVIEW_CHUNK_BYTES = 16 * 1024
        const val COPY_CHUNK_BYTES = 16 * 1024
        const val EXTERNAL_OPEN_CACHE_DIRECTORY = "workspace_open"
        const val EXTERNAL_OPEN_CACHE_TTL_MS = 2L * 24 * 60 * 60 * 1000
        const val CACHE_SPACE_RESERVE_BYTES = 4L * 1024 * 1024
    }
}

private fun workspaceBackend(root: File): FileToolBackend {
    if (!RootAccess.isGranted) return LocalFileToolBackend(root)
    val supervisor = ShellProcessSupervisor()
    return ShellFileToolBackend("android", "root", root.path, root.path) { command, input, limit ->
        runOneShotShell(
            processSupervisor = supervisor,
            identity = "root",
            command = command,
            timeoutSeconds = 20,
            stdin = input,
            maxOutputBytes = limit,
            initMountNamespace = true,
        )
    }
}
