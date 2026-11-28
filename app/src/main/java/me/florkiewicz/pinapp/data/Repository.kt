package me.florkiewicz.pinapp.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.math.max

/** An exported project unpacked into the cache, waiting for the user to accept it. */
class StagedImport(val dir: File, val project: Project) {
    val mediaDir get() = File(dir, "media")
}

/**
 * All projects, held in memory and mirrored to disk. Each project is a self-contained folder:
 *
 *     files/projects/<id>/project.json
 *     files/projects/<id>/media/<uuid>.<ext>
 */
class Repository(private val context: Context, private val scope: CoroutineScope) {
    private val root = File(context.filesDir, "projects")
    private val json = Json { ignoreUnknownKeys = true }

    /** One at a time, in order, so the file on disk never goes backwards. */
    private val disk = Dispatchers.IO.limitedParallelism(1)

    private val _projects = MutableStateFlow<List<Project>>(emptyList())
    val projects: StateFlow<List<Project>> = _projects.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    init {
        scope.launch(disk) {
            _projects.value = loadAll()
            _loaded.value = true
        }
    }

    suspend fun awaitLoaded() {
        loaded.first { it }
    }

    fun project(id: String): Project? = _projects.value.firstOrNull { it.id == id }

    fun mediaDir(projectId: String) = File(File(root, projectId), MEDIA_DIR)

    // region projects

    fun createProject(title: String, description: String = ""): Project {
        val now = System.currentTimeMillis()
        val project = Project(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifEmpty { "Untitled" },
            description = description.trim(),
            createdAt = now,
            updatedAt = now,
        )
        _projects.update { listOf(project) + it }
        persist(project.id)
        return project
    }

    /** Applies [transform] to a project, marks it as just touched and saves it. */
    fun updateProject(id: String, transform: (Project) -> Project) {
        val now = System.currentTimeMillis()
        _projects.update { list ->
            list.map { if (it.id == id) transform(it).copy(updatedAt = now) else it }
                .sortedByDescending { it.updatedAt }
        }
        persist(id)
    }

    fun deleteProject(id: String) {
        _projects.update { list -> list.filterNot { it.id == id } }
        scope.launch(disk) { File(root, id).deleteRecursively() }
    }

    // endregion

    // region items

    fun addItems(projectId: String, drafts: List<ItemDraft>, near: Pair<Float, Float>? = null): List<BoardItem> {
        if (drafts.isEmpty()) return emptyList()
        var created = emptyList<BoardItem>()
        updateProject(projectId) { p ->
            created = Placement.place(p.items, drafts, near)
            p.copy(items = p.items + created)
        }
        return created
    }

    fun updateItem(projectId: String, itemId: String, transform: (BoardItem) -> BoardItem) =
        updateProject(projectId) { p ->
            p.copy(items = p.items.map { if (it.id == itemId) transform(it) else it })
        }

    fun deleteItem(projectId: String, itemId: String) {
        val item = project(projectId)?.items?.firstOrNull { it.id == itemId } ?: return
        updateProject(projectId) { p ->
            p.copy(
                items = p.items.filterNot { it.id == itemId },
                coverItemId = p.coverItemId.takeIf { it != itemId },
            )
        }
        scope.launch(disk) {
            listOfNotNull(item.file, item.thumb).forEach { File(mediaDir(projectId), it).delete() }
        }
    }

    /**
     * Pins whatever another app shared: files are copied into the project, text and links become
     * notes, and a link gets the preview picture of its page when that can be fetched in time.
     * Returns the new items; anything unsupported is left out.
     */
    suspend fun importShared(
        projectId: String,
        uris: List<Uri>,
        mimeHint: String? = null,
        text: String? = null,
        subject: String? = null,
        near: Pair<Float, Float>? = null,
    ): List<BoardItem> {
        lastPreviewProblem = null
        val drafts = withContext(Dispatchers.IO) {
            val fromFiles = uris.mapNotNull { uri ->
                runCatching { importUri(projectId, uri, mimeHint) }
                    .onFailure { Log.w(TAG, "Could not import $uri", it) }
                    .getOrNull()
            }
            fromFiles + listOfNotNull(text?.let { SharedText.toDraft(it, subject) })
        }.map { withLinkPreview(projectId, it) }
        return addItems(projectId, drafts, near)
    }

    // endregion

    // region archives

    /**
     * Writes a project as a zip: `project.json` plus the pictures and videos it refers to under
     * `media/`. Returns false if the project is gone or [target] cannot be written.
     */
    suspend fun exportProject(id: String, target: Uri): Boolean = withContext(Dispatchers.IO) {
        val project = project(id) ?: return@withContext false
        runCatching {
            val out = context.contentResolver.openOutputStream(target, "wt") ?: error("Cannot write to $target")
            out.use { writeArchive(project, it) }
        }.onFailure { Log.e(TAG, "Export of $id failed", it) }.isSuccess
    }

    private fun writeArchive(project: Project, out: OutputStream) {
        ZipOutputStream(out.buffered()).use { zip ->
            // Pictures and videos are compressed already.
            zip.setLevel(Deflater.BEST_SPEED)
            zip.putNextEntry(ZipEntry(PROJECT_FILE))
            zip.write(json.encodeToString(project).toByteArray())
            zip.closeEntry()
            val media = mediaDir(project.id)
            project.items.flatMap { listOfNotNull(it.file, it.thumb) }.distinct().forEach { name ->
                val file = File(media, name)
                if (file.isFile) {
                    zip.putNextEntry(ZipEntry("$MEDIA_DIR/$name"))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /**
     * Unpacks an exported project into the cache so it can be looked at before it is imported.
     * Returns null if [source] is not a PinApp export. Nothing from the archive can end up
     * outside the staging folder: only `project.json` and plainly named files in `media/` are
     * read, and items pointing at anything else lose their file.
     */
    suspend fun stageImport(source: Uri): StagedImport? = withContext(Dispatchers.IO) {
        val staging = File(context.cacheDir, "import")
        staging.deleteRecursively()
        val dir = File(staging, UUID.randomUUID().toString())
        val media = File(dir, MEDIA_DIR).apply { mkdirs() }
        runCatching {
            var project: Project? = null
            var budget = MAX_IMPORT_BYTES
            val input = context.contentResolver.openInputStream(source) ?: error("Cannot read $source")
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    when {
                        entry.isDirectory -> Unit
                        name == PROJECT_FILE -> {
                            val bytes = java.io.ByteArrayOutputStream()
                            budget -= zip.copyLimited(bytes, minOf(budget, MAX_PROJECT_JSON_BYTES))
                            project = json.decodeFromString<Project>(bytes.toString(Charsets.UTF_8.name()))
                        }
                        name.startsWith("$MEDIA_DIR/") && isSafeName(name.removePrefix("$MEDIA_DIR/")) ->
                            File(media, name.removePrefix("$MEDIA_DIR/")).outputStream().use { budget -= zip.copyLimited(it, budget) }
                    }
                }
            }
            val found = project ?: error("No $PROJECT_FILE in archive")
            fun present(name: String?) = name?.takeIf { isSafeName(it) && File(media, it).isFile }
            val items = found.items.mapNotNull { item ->
                val file = present(item.file)
                if (item.type != ItemType.NOTE && file == null) return@mapNotNull null
                item.copy(
                    file = file,
                    thumb = present(item.thumb),
                    width = item.width.coerceIn(Geometry.MIN_WIDTH, Geometry.MAX_WIDTH),
                )
            }
            StagedImport(dir, found.copy(items = items))
        }.onFailure {
            Log.w(TAG, "Not an importable archive: $source", it)
            dir.deleteRecursively()
        }.getOrNull()
    }

    /** Turns a staged import into a new project of its own (never replacing an existing one). */
    suspend fun commitImport(staged: StagedImport): Project = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        val media = File(dir, MEDIA_DIR)
        if (!staged.mediaDir.renameTo(media)) staged.mediaDir.copyRecursively(media, overwrite = true)
        staged.dir.deleteRecursively()
        val project = staged.project.copy(id = id, updatedAt = System.currentTimeMillis())
        _projects.update { listOf(project) + it }
        persist(id)
        project
    }

    /** Copies at most [limit] bytes; an archive that holds more is refused. */
    private fun InputStream.copyLimited(out: OutputStream, limit: Long): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = read(buffer)
            if (read < 0) return total
            total += read
            if (total > limit) error("Archive is too large")
            out.write(buffer, 0, read)
        }
    }

    private fun isSafeName(name: String) = SAFE_NAME.matches(name)

    // endregion

    // region link previews

    private class LinkCard(val title: String?, val file: String, val aspect: Float)

    /** Why a link has no preview, in words that can be shown to the user. */
    private class NoPreview(reason: String) : Exception(reason)

    /**
     * Why the most recent share ended up without a link preview, or null if it got one (or had
     * no link). Lets the share screen say what went wrong instead of failing silently.
     */
    @Volatile
    var lastPreviewProblem: String? = null
        private set

    /**
     * Fetches the page behind [url] and saves the picture it advertises. Waits only so long;
     * the failure says why there is no preview.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun fetchPreview(projectId: String, url: String): Result<LinkCard> {
        val fetch = scope.async(Dispatchers.IO) {
            runCatching { fetchLinkCard(projectId, url) }.recoverCatching { e ->
                Log.w(TAG, "No preview for $url", e)
                throw e as? NoPreview
                    ?: NoPreview("the site could not be reached (${e.javaClass.simpleName}: ${e.message})")
            }
        }
        val result = withTimeoutOrNull(PREVIEW_TIMEOUT_MS) { fetch.await() }
        if (result == null) {
            // Still running: whatever it downloads later is no longer wanted.
            fetch.invokeOnCompletion {
                runCatching { fetch.getCompleted() }.getOrNull()?.getOrNull()
                    ?.let { File(mediaDir(projectId), it.file).delete() }
            }
            return Result.failure(NoPreview("the site took too long to answer"))
        }
        return result
    }

    /** Gives a link note the picture and title its page advertises; without them it stays a plain link. */
    private suspend fun withLinkPreview(projectId: String, draft: ItemDraft): ItemDraft {
        val url = draft.url ?: return draft
        if (draft.type != ItemType.NOTE || draft.file != null) return draft
        val card = fetchPreview(projectId, url)
            .onFailure { lastPreviewProblem = it.message }
            .getOrNull() ?: return draft
        return draft.copy(file = card.file, aspect = card.aspect, title = draft.title.ifBlank { card.title.orEmpty().take(200) })
    }

    /**
     * Tries (again) to get the preview for a link note already on the board. Returns null when
     * the note now has its picture, otherwise the reason it does not.
     */
    suspend fun fetchPreviewFor(projectId: String, itemId: String): String? {
        val item = project(projectId)?.items?.firstOrNull { it.id == itemId } ?: return "the note is gone"
        val url = item.url ?: return "the note has no link"
        val card = fetchPreview(projectId, url).getOrElse { return it.message }
        val old = item.file
        updateItem(projectId, itemId) {
            it.copy(file = card.file, aspect = card.aspect, title = it.title.ifBlank { card.title.orEmpty().take(200) })
        }
        if (old != null) scope.launch(disk) { File(mediaDir(projectId), old).delete() }
        return null
    }

    private fun fetchLinkCard(projectId: String, url: String): LinkCard {
        val page = openConnection(url)
        try {
            val code = page.responseCode
            if (code !in 200..299) throw NoPreview("the site answered with error $code")
            val type = page.contentType.orEmpty().lowercase()
            // The link is a picture itself.
            if (type.startsWith("image/")) return savePreview(projectId, page, title = null)
            if (!type.startsWith("text/html") && !type.startsWith("application/xhtml")) {
                throw NoPreview("the link is neither a web page nor a picture")
            }

            val charset = Regex("""charset=([\w-]+)""").find(type)?.groupValues?.get(1)
                ?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
            val html = page.inputStream.use { input ->
                val bytes = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(32 * 1024)
                while (bytes.size() < MAX_PAGE_BYTES) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    bytes.write(buffer, 0, read)
                }
                bytes.toString(charset.name())
            }
            val meta = LinkPreview.parse(html, page.url.toString())
            val image = meta.image ?: throw NoPreview("the page does not offer a preview picture")
            val picture = openConnection(image)
            try {
                val pictureCode = picture.responseCode
                if (pictureCode !in 200..299) throw NoPreview("the preview picture could not be downloaded (error $pictureCode)")
                return savePreview(projectId, picture, meta.title)
            } finally {
                picture.disconnect()
            }
        } finally {
            page.disconnect()
        }
    }

    /**
     * Opens [url], following redirects by hand: short links hop through several hosts, and the
     * platform does not follow every kind of redirect (308) on its own.
     */
    private fun openConnection(url: String): HttpURLConnection {
        var target = url
        repeat(MAX_REDIRECTS) {
            // Plain http is not allowed on current Android; nearly every site answers on https.
            val secure = if (target.startsWith("http://", ignoreCase = true)) "https://" + target.drop(7) else target
            val connection = (URL(secure).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 6_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", PREVIEW_USER_AGENT)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,image/*;q=0.9,*/*;q=0.5")
            }
            val location = connection.getHeaderField("Location")
            if (connection.responseCode !in REDIRECT_CODES || location.isNullOrBlank()) return connection
            connection.disconnect()
            target = URL(URL(secure), location).toString()
        }
        error("Too many redirects from $url")
    }

    private fun savePreview(projectId: String, connection: HttpURLConnection, title: String?): LinkCard {
        val mime = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
        if (!mime.startsWith("image/")) throw NoPreview("the preview picture is not a picture")
        val dir = mediaDir(projectId).apply { mkdirs() }
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)?.takeIf { isSafeName("x.$it") } ?: "jpg"
        val file = File(dir, "${UUID.randomUUID()}.$extension")
        val aspect = runCatching {
            connection.inputStream.use { input -> file.outputStream().use { input.copyLimited(it, MAX_PREVIEW_BYTES) } }
            readImageAspect(file)
        }.getOrNull()
        if (aspect == null) {
            file.delete()
            throw NoPreview("the preview picture could not be read")
        }
        return LinkCard(title, file.name, aspect)
    }

    // endregion

    // region import

    private fun importUri(projectId: String, uri: Uri, mimeHint: String?): ItemDraft? {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)
            ?: MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(uri.toString()).lowercase())
            ?: mimeHint
            ?: return null

        if (mime.startsWith("text/")) {
            val content = resolver.openInputStream(uri)?.use { input ->
                val buffer = CharArray(20_000)
                val read = input.reader().read(buffer)
                if (read > 0) String(buffer, 0, read) else ""
            }
            return content?.let { SharedText.toDraft(it, null) }
        }

        val isVideo = mime.startsWith("video/")
        if (!isVideo && !mime.startsWith("image/")) return null

        val dir = mediaDir(projectId).apply { mkdirs() }
        val name = UUID.randomUUID().toString()
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: if (isVideo) "mp4" else "jpg"
        val file = File(dir, "$name.$extension")
        val copied = resolver.openInputStream(uri)?.use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        if (copied == null || copied == 0L) {
            file.delete()
            return null
        }

        return if (isVideo) {
            val (aspect, frame) = readVideo(file)
            val thumb = frame?.let { bitmap ->
                File(dir, "${name}_thumb.jpg").also { out ->
                    out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                }.name
            }
            ItemDraft(ItemType.VIDEO, file = file.name, thumb = thumb, aspect = aspect)
        } else {
            val aspect = readImageAspect(file)
            if (aspect == null) {
                file.delete()
                null
            } else {
                ItemDraft(ItemType.IMAGE, file = file.name, aspect = aspect)
            }
        }
    }

    /** Width / height as displayed, or null if this is not a picture Android can decode. */
    private fun readImageAspect(file: File): Float? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        val orientation = runCatching {
            ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val sideways = orientation in setOf(
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_270,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE,
        )
        val ratio = options.outWidth.toFloat() / options.outHeight
        return if (sideways) 1 / ratio else ratio
    }

    private fun readVideo(file: File): Pair<Float, Bitmap?> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            fun meta(key: Int) = retriever.extractMetadata(key)?.toFloatOrNull() ?: 0f
            val w = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt()
            val frame = retriever.frameAtTime?.let { full ->
                val longest = max(full.width, full.height)
                if (longest <= THUMB_SIZE) full
                else Bitmap.createScaledBitmap(
                    full, full.width * THUMB_SIZE / longest, full.height * THUMB_SIZE / longest, true,
                )
            }
            val aspect = when {
                // Decoded frames already have the rotation applied.
                frame != null -> frame.width.toFloat() / frame.height
                w > 0 && h > 0 -> if (rotation % 180 != 0) h / w else w / h
                else -> 16f / 9f
            }
            aspect to frame
        } catch (e: Exception) {
            Log.w(TAG, "Could not read video $file", e)
            16f / 9f to null
        } finally {
            runCatching { retriever.release() }
        }
    }

    // endregion

    // region disk

    private fun loadAll(): List<Project> =
        root.listFiles().orEmpty().mapNotNull { dir ->
            val file = File(dir, PROJECT_FILE)
            if (!file.isFile) return@mapNotNull null
            runCatching { json.decodeFromString<Project>(file.readText()) }
                .onFailure { Log.e(TAG, "Unreadable project in $dir", it) }
                .getOrNull()
        }.sortedByDescending { it.updatedAt }

    /** Saves the project as it is when the write runs, so bursts of edits collapse naturally. */
    private fun persist(id: String) {
        scope.launch(disk) {
            val project = project(id) ?: return@launch
            runCatching {
                val dir = File(root, id).apply { mkdirs() }
                val tmp = File(dir, "$PROJECT_FILE.tmp")
                tmp.writeText(json.encodeToString(project))
                if (!tmp.renameTo(File(dir, PROJECT_FILE))) error("rename failed")
            }.onFailure { Log.e(TAG, "Could not save project $id", it) }
        }
    }

    // endregion

    private companion object {
        const val TAG = "PinApp"
        const val PROJECT_FILE = "project.json"
        const val THUMB_SIZE = 1280
        const val MEDIA_DIR = "media"
        const val PREVIEW_TIMEOUT_MS = 10_000L
        const val MAX_REDIRECTS = 8
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        const val MAX_PAGE_BYTES = 1024 * 1024
        const val MAX_PREVIEW_BYTES = 20L * 1024 * 1024
        // Sites tend to serve their preview tags only to something that looks like a browser.
        const val PREVIEW_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        const val MAX_IMPORT_BYTES = 4L * 1024 * 1024 * 1024
        const val MAX_PROJECT_JSON_BYTES = 32L * 1024 * 1024
        val SAFE_NAME = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]{0,127}")
    }
}
