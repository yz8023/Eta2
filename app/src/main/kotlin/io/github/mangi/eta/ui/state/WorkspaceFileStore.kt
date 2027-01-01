package io.github.mangi.eta.ui.state

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import java.nio.file.FileVisitOption
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.LinkedHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class WorkspaceEntry(val path: String, val name: String, val directory: Boolean, val size: Long)

internal data class WorkspaceFilePreview(
    val text: String?,
    val sizeBytes: Long,
    val truncated: Boolean,
    val image: ImageBitmap? = null,
    val pdfPage: ImageBitmap? = null,
    val pdfPageCount: Int? = null,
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
    private val previewCache = object : LinkedHashMap<String, CachedWorkspacePreview>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, CachedWorkspacePreview>?,
        ): Boolean = size > PREVIEW_CACHE_ENTRIES
    }
    val rootPath: String get() = root.absolutePath

    suspend fun list(path: String): List<WorkspaceEntry> = withContext(Dispatchers.IO) {
        if (createRootIfMissing && !root.mkdirs() && !root.isDirectory) {
            throw IOException("WORKSPACE_DIRECTORY_UNAVAILABLE")
        }
        val backend = backendFor(root)
        val resolvedRoot = resolveRoot(backend)
        listEntries(backend, path, resolvedRoot)
    }

    /** Builds a bounded filename-only index for chat completion; file contents are never read. */
    suspend fun listFilesRecursively(
        maxDepth: Int = MENTION_INDEX_MAX_DEPTH,
        maxFiles: Int = MENTION_INDEX_MAX_FILES,
    ): List<WorkspaceEntry> = withContext(Dispatchers.IO) {
        if (createRootIfMissing && !root.mkdirs() && !root.isDirectory) {
            throw IOException("WORKSPACE_DIRECTORY_UNAVAILABLE")
        }
        val backend = backendFor(root)
        val resolvedRoot = resolveRoot(backend)
        val activeJob = currentCoroutineContext()[Job]
        listReadableHostFiles(
            rootPath = File(resolvedRoot),
            maxDepth = maxDepth,
            maxFiles = maxFiles,
            activeJob = activeJob,
        )?.let { return@withContext it }

        if (backend is ShellFileToolBackend) {
            return@withContext backend.listFilePathsRecursively(
                absoluteRoot = resolvedRoot,
                maxDepth = maxDepth,
                maxFiles = maxFiles,
                ignoredDirectoryNames = MENTION_INDEX_IGNORED_DIRECTORIES,
                maxOutputBytes = MENTION_INDEX_MAX_OUTPUT_BYTES,
            ).map { relativePath ->
                WorkspaceEntry(
                    path = relativePath,
                    name = File(relativePath).name,
                    directory = false,
                    size = 0L,
                )
            }
        }

        val result = mutableListOf<WorkspaceEntry>()
        var visitedDirectories = 0

        suspend fun visit(path: String, depth: Int) {
            activeJob?.ensureActive()
            if (depth > maxDepth || result.size >= maxFiles || visitedDirectories >= MENTION_INDEX_MAX_DIRECTORIES) {
                return
            }
            visitedDirectories++
            listEntries(backend, path, resolvedRoot).forEach { entry ->
                activeJob?.ensureActive()
                if (entry.directory) {
                    if (entry.name !in MENTION_INDEX_IGNORED_DIRECTORIES) {
                        visit(entry.path, depth + 1)
                    }
                } else {
                    result += entry
                    if (result.size >= maxFiles) return
                }
            }
        }

        visit("", 0)
        result
    }

    /**
     * Most Eta/project workspaces are readable by the app UID. Walking those with NIO avoids
     * turning a filename suggestion into hundreds of shell/stat calls when Root is enabled.
     * Root-only imported workspaces fall through to ShellFileToolBackend's single bounded find.
     */
    private fun listReadableHostFiles(
        rootPath: File,
        maxDepth: Int,
        maxFiles: Int,
        activeJob: Job?,
    ): List<WorkspaceEntry>? {
        if (!rootPath.isDirectory || !rootPath.canRead()) return null
        val start = rootPath.toPath()
        val result = mutableListOf<WorkspaceEntry>()
        var visitedDirectories = 0
        var rootFailure = false
        return try {
            Files.walkFileTree(
                start,
                emptySet<FileVisitOption>(),
                (maxDepth + 1).coerceAtLeast(1),
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(
                        dir: Path,
                        attrs: BasicFileAttributes,
                    ): FileVisitResult {
                        activeJob?.ensureActive()
                        val depth = if (dir == start) 0 else start.relativize(dir).nameCount
                        if (depth > maxDepth) return FileVisitResult.SKIP_SUBTREE
                        if (dir != start && dir.fileName?.toString() in MENTION_INDEX_IGNORED_DIRECTORIES) {
                            return FileVisitResult.SKIP_SUBTREE
                        }
                        if (visitedDirectories >= MENTION_INDEX_MAX_DIRECTORIES) {
                            return FileVisitResult.SKIP_SUBTREE
                        }
                        visitedDirectories++
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(
                        file: Path,
                        attrs: BasicFileAttributes,
                    ): FileVisitResult {
                        activeJob?.ensureActive()
                        if (attrs.isRegularFile) {
                            val relative = start.relativize(file)
                            result += WorkspaceEntry(
                                path = relative.toString(),
                                name = file.fileName?.toString().orEmpty(),
                                directory = false,
                                size = attrs.size(),
                            )
                            if (result.size >= maxFiles) return FileVisitResult.TERMINATE
                        }
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                        activeJob?.ensureActive()
                        if (file == start) {
                            rootFailure = true
                            return FileVisitResult.TERMINATE
                        }
                        return FileVisitResult.CONTINUE
                    }
                },
            )
            if (rootFailure) {
                null
            } else {
                result.sortedBy { it.path.lowercase() }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private suspend fun listEntries(
        backend: FileToolBackend,
        path: String,
        resolvedRoot: String,
    ): List<WorkspaceEntry> {
        val directory = resolve(backend, path, resolvedRoot)
        val entries = mutableListOf<WorkspaceEntry>()
        var offset = 0
        var revision: String? = null
        do {
            currentCoroutineContext().ensureActive()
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
        return entries.sortedWith(compareByDescending<WorkspaceEntry> { it.directory }.thenBy { it.name.lowercase() })
    }

    suspend fun importFile(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        AgentFileReferenceGateway.importDocumentUri(appContext, uri) is AgentFileReferenceGateway.Resolution.Success
    }

    suspend fun exportFile(path: String, destination: Uri) = withContext(Dispatchers.IO) {
        val backend = backendFor(root)
        val source = resolve(backend, path, resolveRoot(backend))
        val stat = backend.stat(source)
        check(stat.kind == FileToolKind.FILE) { "WORKSPACE_NOT_FILE" }
        require(stat.sizeBytes >= 0L) { "WORKSPACE_INVALID_SIZE" }
        val output = appContext.contentResolver.openOutputStream(destination, "w")
            ?: throw java.io.IOException("EXPORT_UNAVAILABLE")
        var completed = false
        try {
            var copiedBytes = 0L
            output.use { destinationStream ->
                val file = File(source)
                if (file.isFile && file.canRead()) {
                    file.inputStream().buffered().use { input ->
                        val buffer = ByteArray(COPY_CHUNK_BYTES)
                        while (true) {
                            ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            check(count.toLong() <= stat.sizeBytes - copiedBytes) {
                                "WORKSPACE_FILE_CHANGED"
                            }
                            destinationStream.write(buffer, 0, count)
                            copiedBytes += count
                        }
                    }
                } else {
                    while (copiedBytes < stat.sizeBytes) {
                        ensureActive()
                        val requested = minOf(16 * 1024L, stat.sizeBytes - copiedBytes).toInt()
                        val bytes = backend.readBytes(source, copiedBytes, requested)
                        check(bytes.isNotEmpty() && bytes.size <= requested) {
                            "WORKSPACE_FILE_CHANGED"
                        }
                        destinationStream.write(bytes)
                        copiedBytes += bytes.size
                    }
                }
            }
            check(copiedBytes == stat.sizeBytes) { "WORKSPACE_FILE_CHANGED" }
            check(backend.stat(source).revision == stat.revision) { "WORKSPACE_FILE_CHANGED" }
            completed = true
        } finally {
            if (!completed) {
                runCatching {
                    if (destination.scheme == "file") {
                        destination.path?.let(::File)?.delete()
                    } else {
                        appContext.contentResolver.delete(destination, null, null)
                    }
                }
            }
        }
    }

    suspend fun previewFile(path: String): WorkspaceFilePreview = withContext(Dispatchers.IO) {
        val backend = backendFor(root)
        val source = resolve(backend, path, resolveRoot(backend))
        val stat = backend.stat(source)
        check(stat.kind == FileToolKind.FILE) { "WORKSPACE_NOT_FILE" }
        synchronized(previewCache) {
            previewCache[source]?.takeIf { it.revision == stat.revision }?.let {
                return@withContext it.preview
            }
        }

        val byteLimit = minOf(stat.sizeBytes, PREVIEW_MAX_BYTES.toLong()).toInt()
        val output = ByteArrayOutputStream(byteLimit)
        var offset = 0L
        val sourceFile = File(source)
        if (sourceFile.isFile && sourceFile.canRead()) {
            sourceFile.inputStream().buffered().use { input ->
                val buffer = ByteArray(PREVIEW_CHUNK_BYTES)
                while (offset < byteLimit) {
                    ensureActive()
                    val requested = minOf(buffer.size.toLong(), byteLimit - offset).toInt()
                    val count = input.read(buffer, 0, requested)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    offset += count
                }
            }
        } else {
            while (offset < byteLimit) {
                ensureActive()
                val requested = minOf(PREVIEW_CHUNK_BYTES.toLong(), byteLimit - offset).toInt()
                val chunk = backend.readBytes(source, offset, requested)
                if (chunk.isEmpty()) break
                output.write(chunk)
                offset += chunk.size
            }
        }
        val bytes = output.toByteArray()
        val visualPreview = decodeVisualPreview(path, source, stat.sizeBytes)
        val preview = WorkspaceFilePreview(
            text = decodeTextPreview(bytes, truncated = stat.sizeBytes > bytes.size),
            sizeBytes = stat.sizeBytes,
            truncated = stat.sizeBytes > bytes.size,
            image = visualPreview.image,
            pdfPage = visualPreview.pdfPage,
            pdfPageCount = visualPreview.pdfPageCount,
        )
        check(backend.stat(source).revision == stat.revision) { "WORKSPACE_FILE_CHANGED" }
        synchronized(previewCache) {
            previewCache[source] = CachedWorkspacePreview(stat.revision, preview)
        }
        preview
    }

    private suspend fun decodeVisualPreview(
        requestPath: String,
        source: String,
        sizeBytes: Long,
    ): VisualPreview {
        val extension = File(source).extension.lowercase()
        if (extension !in IMAGE_EXTENSIONS && extension != "pdf") return VisualPreview()
        if (sizeBytes !in 1..VISUAL_PREVIEW_MAX_FILE_BYTES) return VisualPreview()
        val sourceFile = File(source)
        val readable = if (sourceFile.isFile && sourceFile.canRead()) {
            sourceFile
        } else {
            try {
                fileForExternalOpen(requestPath)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        } ?: return VisualPreview()
        return if (extension == "pdf") decodePdfPreview(readable) else decodeImagePreview(readable)
    }

    private fun decodeImagePreview(file: File): VisualPreview = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return VisualPreview()
        val sample = calculatePreviewSample(bounds.outWidth, bounds.outHeight)
        val bitmap = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: return VisualPreview()
        VisualPreview(image = bitmap.asImageBitmap())
    }.getOrDefault(VisualPreview())

    private fun decodePdfPreview(file: File): VisualPreview = runCatching {
        PdfRenderer(
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY),
        ).use { renderer ->
            if (renderer.pageCount <= 0) return VisualPreview()
            renderer.openPage(0).use { page ->
                val sample = calculatePreviewSample(page.width, page.height)
                val bitmap = Bitmap.createBitmap(
                    (page.width / sample).coerceAtLeast(1),
                    (page.height / sample).coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                VisualPreview(
                    pdfPage = bitmap.asImageBitmap(),
                    pdfPageCount = renderer.pageCount,
                )
            }
        }
    }.getOrDefault(VisualPreview())

    private fun calculatePreviewSample(width: Int, height: Int): Int {
        var sample = 1
        while (maxOf(width / sample, height / sample) > VISUAL_PREVIEW_MAX_DIMENSION) {
            sample *= 2
        }
        return sample
    }

    /**
     * Return the original only when both Eta can read it and the configured FileProvider paths
     * include it. Root-created and imported-app files are staged into the shared cache directory.
     */
    suspend fun fileForExternalOpen(path: String): File = withContext(Dispatchers.IO) {
        val backend = backendFor(root)
        val source = resolve(backend, path, resolveRoot(backend))
        val stat = backend.stat(source)
        check(stat.kind == FileToolKind.FILE) { "WORKSPACE_NOT_FILE" }
        val sourceFile = File(source)
        if (
            sourceFile.isFile &&
            sourceFile.canRead() &&
            isInsideDeclaredFileProviderPath(sourceFile)
        ) {
            return@withContext sourceFile
        }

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
                var copiedBytes = 0L
                if (sourceFile.isFile && sourceFile.canRead()) {
                    sourceFile.inputStream().buffered().use { input ->
                        val buffer = ByteArray(COPY_CHUNK_BYTES)
                        while (true) {
                            ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            check(count.toLong() <= stat.sizeBytes - copiedBytes) {
                                "WORKSPACE_FILE_CHANGED"
                            }
                            output.write(buffer, 0, count)
                            copiedBytes += count
                        }
                    }
                } else {
                    while (copiedBytes < stat.sizeBytes) {
                        ensureActive()
                        val requested = minOf(COPY_CHUNK_BYTES.toLong(), stat.sizeBytes - copiedBytes).toInt()
                        val bytes = backend.readBytes(source, copiedBytes, requested)
                        check(bytes.isNotEmpty() && bytes.size <= requested) { "WORKSPACE_FILE_CHANGED" }
                        output.write(bytes)
                        copiedBytes += bytes.size
                    }
                }
                check(copiedBytes == stat.sizeBytes) { "WORKSPACE_FILE_CHANGED" }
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

    private data class CachedWorkspacePreview(
        val revision: String,
        val preview: WorkspaceFilePreview,
    )

    private data class VisualPreview(
        val image: ImageBitmap? = null,
        val pdfPage: ImageBitmap? = null,
        val pdfPageCount: Int? = null,
    )

    private fun isInsideDeclaredFileProviderPath(file: File): Boolean {
        val candidate = runCatching { file.canonicalFile.toPath() }.getOrNull() ?: return false
        val declaredRoots = listOf(
            File(appContext.filesDir, "generated_images"),
            File(appContext.filesDir, "terminal-user/workspace"),
            File(appContext.filesDir, "terminal/workspace"),
            File(appContext.cacheDir, "shared_images"),
            File(appContext.cacheDir, EXTERNAL_OPEN_CACHE_DIRECTORY),
        )
        return declaredRoots.any { root ->
            runCatching { candidate.startsWith(root.canonicalFile.toPath()) }.getOrDefault(false)
        }
    }

    private companion object {
        const val MENTION_INDEX_MAX_DEPTH = 5
        const val MENTION_INDEX_MAX_FILES = 400
        const val MENTION_INDEX_MAX_DIRECTORIES = 256
        const val MENTION_INDEX_MAX_OUTPUT_BYTES = 1024 * 1024
        val MENTION_INDEX_IGNORED_DIRECTORIES = setOf(
            ".git",
            ".gradle",
            ".idea",
            ".cache",
            "build",
            "node_modules",
            "target",
        )
        const val PREVIEW_MAX_BYTES = 128 * 1024
        const val PREVIEW_CHUNK_BYTES = 128 * 1024
        const val COPY_CHUNK_BYTES = 256 * 1024
        const val PREVIEW_CACHE_ENTRIES = 4
        const val VISUAL_PREVIEW_MAX_FILE_BYTES = 24L * 1024 * 1024
        const val VISUAL_PREVIEW_MAX_DIMENSION = 960
        val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")
        const val EXTERNAL_OPEN_CACHE_DIRECTORY = "workspace_open"
        const val EXTERNAL_OPEN_CACHE_TTL_MS = 2L * 24 * 60 * 60 * 1000
        const val CACHE_SPACE_RESERVE_BYTES = 4L * 1024 * 1024
    }
}

private fun workspaceBackend(root: File): FileToolBackend {
    if (root.isDirectory && root.canRead() && root.canExecute()) {
        return LocalFileToolBackend(root)
    }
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
