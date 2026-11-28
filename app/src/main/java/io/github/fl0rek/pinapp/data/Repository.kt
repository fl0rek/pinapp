package io.github.fl0rek.pinapp.data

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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import kotlin.math.max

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

    fun mediaDir(projectId: String) = File(File(root, projectId), "media")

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
     * notes. Returns the new items; anything unsupported is left out.
     */
    suspend fun importShared(
        projectId: String,
        uris: List<Uri>,
        mimeHint: String? = null,
        text: String? = null,
        subject: String? = null,
        near: Pair<Float, Float>? = null,
    ): List<BoardItem> {
        val drafts = withContext(Dispatchers.IO) {
            val fromFiles = uris.mapNotNull { uri ->
                runCatching { importUri(projectId, uri, mimeHint) }
                    .onFailure { Log.w(TAG, "Could not import $uri", it) }
                    .getOrNull()
            }
            val fromText = text?.let { SharedText.toDraft(it, subject) }
            fromFiles + listOfNotNull(fromText)
        }
        return addItems(projectId, drafts, near)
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
    }
}
