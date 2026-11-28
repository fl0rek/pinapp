package me.florkiewicz.pinapp.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import me.florkiewicz.pinapp.data.BoardItem
import me.florkiewicz.pinapp.data.ItemDraft
import me.florkiewicz.pinapp.data.ItemType
import me.florkiewicz.pinapp.data.Project
import me.florkiewicz.pinapp.data.Repository
import me.florkiewicz.pinapp.data.picture
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt
import kotlin.random.Random

/** State of the note editor: a brand-new note, or an existing one. */
private data class NoteEdit(val item: BoardItem?)

@Composable
fun BoardScreen(project: Project, repo: Repository, onBack: () -> Unit, onDelete: () -> Unit) {
    val density = LocalDensity.current.density
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val state = remember(project.id) { BoardState() }
    val mediaDir = remember(project.id) { repo.mediaDir(project.id) }

    var viewingId by remember { mutableStateOf<String?>(null) }
    var noteEdit by remember { mutableStateOf<NoteEdit?>(null) }
    var editingDetails by remember { mutableStateOf(false) }
    var confirmDeleteProject by remember { mutableStateOf(false) }
    var addMenuOpen by remember { mutableStateOf(false) }
    var framed by remember(project.id) { mutableStateOf(false) }

    SideEffect {
        state.density = density
        state.items = project.items
        state.onHaptic = { haptics.performHapticFeedback(it) }
        state.onCommit = { held ->
            // Whatever was handled last ends up on top of the pile.
            repo.updateProject(project.id) { p ->
                val top = (p.items.maxOfOrNull { it.z } ?: 0) + 1
                p.copy(
                    items = p.items.map {
                        if (it.id == held.id) {
                            it.copy(x = held.x, y = held.y, width = held.width, rotation = held.rotation, z = top)
                        } else it
                    },
                )
            }
        }
    }
    LaunchedEffect(project.items) { state.reconcile() }
    LaunchedEffect(state.viewport) {
        if (!framed && state.viewport != IntSize.Zero) {
            state.fit(project.items)
            framed = true
        }
    }

    fun glideTo(target: Offset) = scope.launch {
        animate(Offset.VectorConverter, state.offset, target, animationSpec = spring(stiffness = Spring.StiffnessLow)) { v, _ ->
            state.offset = v
        }
    }

    fun reveal(item: BoardItem?) {
        if (item != null && !state.isInView(item.x, item.y)) glideTo(state.offsetCentredOn(item.x, item.y))
    }

    fun open(item: BoardItem) {
        if (item.type == ItemType.NOTE) noteEdit = NoteEdit(item) else viewingId = item.id
    }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isNotEmpty()) {
            val near = state.viewCentre()
            scope.launch {
                // Copying must finish even if the user leaves the board meanwhile.
                val added = withContext(NonCancellable) { repo.importShared(project.id, uris, near = near) }
                reveal(added.firstOrNull())
            }
        }
    }

    val context = LocalContext.current
    val exportTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            scope.launch {
                val done = withContext(NonCancellable) { repo.exportProject(project.id, uri) }
                Toast.makeText(context, if (done) "Project exported" else "Export failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val selected = project.items.firstOrNull { it.id == state.selectedId }
    val viewing = project.items.firstOrNull { it.id == viewingId }

    BackHandler {
        when {
            addMenuOpen -> addMenuOpen = false
            state.selectedId != null -> state.selectedId = null
            else -> onBack()
        }
    }

    Box(Modifier.fillMaxSize().background(Cork)) {
        Column(Modifier.fillMaxSize()) {
            BoardHeader(
                project = project,
                onBack = onBack,
                onEdit = { editingDetails = true },
                onDelete = { confirmDeleteProject = true },
                onExport = { exportTo.launch(exportFileName(project.title)) },
            )
            Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                BoardCanvas(
                    items = project.items,
                    state = state,
                    mediaDir = mediaDir,
                    onTap = { hit ->
                        addMenuOpen = false
                        when {
                            hit == null -> state.selectedId = null
                            state.selectedId == hit.item.id -> open(hit.item)
                            else -> {
                                state.selectedId = hit.item.id
                                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            }
                        }
                    },
                )
                if (project.items.isEmpty()) EmptyBoardHint(Modifier.align(Alignment.Center))

                androidx.compose.animation.AnimatedVisibility(
                    visible = selected == null,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                    modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(16.dp),
                ) {
                    FrameButton(onClick = {
                        val before = state.scale
                        state.fit(project.items)
                        if (before != state.scale) haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    })
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = selected == null,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                    modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp),
                ) {
                    AddMenu(
                        open = addMenuOpen,
                        onToggle = { addMenuOpen = !addMenuOpen },
                        onNote = {
                            addMenuOpen = false
                            noteEdit = NoteEdit(null)
                        },
                        onMedia = {
                            addMenuOpen = false
                            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                        },
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = selected != null,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it },
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp),
                ) {
                    // Keeps showing the last selection while the bar slides away.
                    var shown by remember { mutableStateOf(selected) }
                    if (selected != null) shown = selected
                    shown?.let { item ->
                        ItemActions(
                            item = item,
                            isCover = project.coverItemId == item.id,
                            onOpen = { open(item) },
                            onLink = { item.url?.let { openLink(context, it) } },
                            onPreview = {
                                Toast.makeText(context, "Fetching preview…", Toast.LENGTH_SHORT).show()
                                scope.launch {
                                    val problem = withContext(NonCancellable) { repo.fetchPreviewFor(project.id, item.id) }
                                    if (problem != null) {
                                        Toast.makeText(context, "No preview: $problem", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            onBack = {
                                repo.updateProject(project.id) { p ->
                                    val bottom = (p.items.minOfOrNull { it.z } ?: 0) - 1
                                    p.copy(items = p.items.map { if (it.id == item.id) it.copy(z = bottom) else it })
                                }
                                state.selectedId = null
                            },
                            onCover = {
                                repo.updateProject(project.id) { p ->
                                    p.copy(coverItemId = if (p.coverItemId == item.id) null else item.id)
                                }
                            },
                            onDelete = {
                                state.selectedId = null
                                repo.deleteItem(project.id, item.id)
                            },
                        )
                    }
                }
            }
        }

        viewing?.let { MediaViewer(it, mediaDir, onClose = { viewingId = null }) }
    }

    noteEdit?.let { edit ->
        NoteEditor(
            item = edit.item,
            onDismiss = { noteEdit = null },
            onSave = { title, text, color ->
                noteEdit = null
                val existing = edit.item
                if (existing != null) {
                    repo.updateItem(project.id, existing.id) { it.copy(title = title, text = text, color = color) }
                } else if (title.isNotBlank() || text.isNotBlank()) {
                    val draft = ItemDraft(ItemType.NOTE, title = title, text = text, color = color)
                    reveal(repo.addItems(project.id, listOf(draft), near = state.viewCentre()).firstOrNull())
                }
            },
            onDelete = edit.item?.let { existing ->
                {
                    noteEdit = null
                    state.selectedId = null
                    repo.deleteItem(project.id, existing.id)
                }
            },
        )
    }

    if (editingDetails) {
        ProjectDialog(
            heading = "Project",
            confirmLabel = "Save",
            initialTitle = project.title,
            initialDescription = project.description,
            onDismiss = { editingDetails = false },
            onConfirm = { title, description ->
                editingDetails = false
                repo.updateProject(project.id) { it.copy(title = title.trim(), description = description.trim()) }
            },
        )
    }

    if (confirmDeleteProject) {
        AlertDialog(
            onDismissRequest = { confirmDeleteProject = false },
            containerColor = Card,
            title = { Text("Delete “${project.title}”?") },
            text = { Text("The board and everything pinned to it will be removed from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDeleteProject = false
                    onDelete()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteProject = false }) { Text("Cancel") } },
        )
    }
}

/** "Kitchen remodel" → "Kitchen remodel.zip", minus anything a file name cannot hold. */
internal fun exportFileName(title: String) =
    title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").trim().take(80).ifEmpty { "board" } + ".zip"

/** A paper label along the top of the board with the project's title and description. */
@Composable
private fun BoardHeader(
    project: Project,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Surface(color = Paper, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth().zIndex(1f)) {
        Row(
            Modifier.statusBarsPadding().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to projects")
            }
            Column(
                Modifier
                    .weight(1f)
                    .clickable(onClickLabel = "Edit title and description", onClick = onEdit)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Text(
                    project.title,
                    fontFamily = Handwriting,
                    fontWeight = FontWeight.Bold,
                    fontSize = 30.sp,
                    lineHeight = 34.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    project.description.ifBlank { "Add a description…" },
                    color = if (project.description.isBlank()) InkSoft.copy(alpha = 0.6f) else InkSoft,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = Card) {
                    DropdownMenuItem(
                        text = { Text("Edit title and description") },
                        onClick = {
                            menuOpen = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete project") },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Export project") },
                        onClick = {
                            menuOpen = false
                            onExport()
                        },
                    )
                }
            }
        }
    }
}

private enum class Gesture { Undecided, DragItem, TurnItem, PanBoard, Pinch }

/**
 * The cork and everything on it. One gesture handler decides what a touch means:
 * drag on an item moves it, drag on its corner handle resizes and turns it, drag on bare cork
 * pans, two fingers pan and zoom, and a touch that never moves is a tap.
 */
@Composable
internal fun BoardCanvas(
    items: List<BoardItem>,
    state: BoardState,
    mediaDir: File,
    onTap: (Hit?) -> Unit,
    /** When false the board can only be looked around: nothing on it reacts to touch. */
    interactive: Boolean = true,
) {
    val density = LocalDensity.current
    val handleRadius = with(density) { 26.dp.toPx() }
    val tapHandler by androidx.compose.runtime.rememberUpdatedState(onTap)

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { state.viewport = it }
            .pointerInput(state, interactive) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val hit = if (interactive) state.hitTest(down.position, handleRadius) else null
                    var gesture = Gesture.Undecided
                    var travel = Offset.Zero

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break

                        if (pressed.size >= 2) {
                            // A second finger always means the board itself.
                            if (gesture == Gesture.DragItem || gesture == Gesture.TurnItem) state.release()
                            gesture = Gesture.Pinch
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (centroid != Offset.Unspecified) {
                                state.zoomBy(event.calculateZoom(), centroid)
                                state.panBy(event.calculatePan())
                            }
                        } else {
                            val pointer = pressed.first()
                            val delta = pointer.positionChange()
                            if (gesture == Gesture.Undecided) {
                                travel += delta
                                if (travel.getDistance() > viewConfiguration.touchSlop) {
                                    gesture = when (hit) {
                                        is Hit.Handle -> Gesture.TurnItem.also { state.beginResize(hit.item, pointer.position) }
                                        is Hit.Body -> Gesture.DragItem.also { state.beginDrag(hit.item) }
                                        null -> Gesture.PanBoard
                                    }
                                }
                            } else when (gesture) {
                                Gesture.DragItem -> state.dragBy(delta)
                                Gesture.TurnItem -> state.resizeTo(pointer.position)
                                else -> state.panBy(delta)
                            }
                        }
                        event.changes.forEach { it.consume() }
                    }

                    when (gesture) {
                        Gesture.Undecided -> tapHandler(hit)
                        Gesture.DragItem, Gesture.TurnItem -> state.release()
                        else -> Unit
                    }
                }
            },
    ) {
        CorkSurface(state)

        val held = state.held
        Layout(
            content = {
                items.forEach { item ->
                    key(item.id) {
                        val shown = if (held != null && held.id == item.id) {
                            item.copy(width = held.width, rotation = held.rotation)
                        } else item
                        BoardItemView(
                            item = shown,
                            mediaDir = mediaDir,
                            lifted = state.liftedId == item.id,
                            selected = state.selectedId == item.id,
                            cameraScale = { state.scale },
                        )
                    }
                }
            },
            modifier = Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = state.scale
                scaleY = state.scale
                translationX = state.offset.x
                translationY = state.offset.y
            },
        ) { measurables, constraints ->
            val placeables = measurables.map { it.measure(Constraints()) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                // Read here so that dragging only re-places items instead of recomposing them.
                val current = state.held
                val lifted = state.liftedId
                placeables.forEachIndexed { index, placeable ->
                    val item = items[index]
                    state.sizes[item.id] = IntSize(placeable.width, placeable.height)
                    val x = if (current?.id == item.id) current.x else item.x
                    val y = if (current?.id == item.id) current.y else item.y
                    placeable.place(
                        x = (x * this@Layout.density - placeable.width / 2f).roundToInt(),
                        y = (y * this@Layout.density - placeable.height / 2f).roundToInt(),
                        zIndex = if (lifted == item.id) Float.MAX_VALUE else item.z.toFloat(),
                    )
                }
            }
        }
    }
}

/** Cork that pans and zooms with the board, under a fixed vignette that gives it some depth. */
@Composable
private fun CorkSurface(state: BoardState) {
    val density = LocalDensity.current.density
    val cork = remember(density) {
        ShaderBrush(ImageShader(corkTile(density).asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    }
    Canvas(Modifier.fillMaxSize()) {
        val s = state.scale
        val o = state.offset
        withTransform({
            translate(o.x, o.y)
            scale(s, s, pivot = Offset.Zero)
        }) {
            drawRect(cork, topLeft = Offset(-o.x / s, -o.y / s), size = Size(size.width / s, size.height / s))
        }
        drawRect(
            Brush.radialGradient(
                0.55f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.22f),
                center = center,
                radius = size.maxDimension * 0.75f,
            ),
        )
    }
}

/** A seamless tile of speckled cork, generated once. */
private fun corkTile(density: Float): Bitmap {
    val size = (192 * density).roundToInt().coerceIn(192, 768)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(0xFFC49A6C.toInt())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val random = Random(7)
    val tones = intArrayOf(0xFF8E6539.toInt(), 0xFFA97C4C.toInt(), 0xFFDDB98C.toInt(), 0xFFB58957.toInt(), 0xFFE7C89F.toInt(), 0xFF7A5630.toInt())
    repeat(size * size / 55) {
        paint.color = tones[random.nextInt(tones.size)]
        paint.alpha = 70 + random.nextInt(130)
        val x = random.nextFloat() * size
        val y = random.nextFloat() * size
        val rx = (0.4f + random.nextFloat() * 1.5f) * density
        val ry = (0.4f + random.nextFloat() * 1.1f) * density
        // Drawn again on the far side when it crosses an edge, so the tile repeats invisibly.
        for (dx in intArrayOf(-size, 0, size)) for (dy in intArrayOf(-size, 0, size)) {
            canvas.drawOval(x + dx - rx, y + dy - ry, x + dx + rx, y + dy + ry, paint)
        }
    }
    return bitmap
}

@Composable
private fun EmptyBoardHint(modifier: Modifier = Modifier) {
    Text(
        "Nothing pinned yet.\nAdd a note or a photo, or share\nto PinApp from any other app.",
        modifier = modifier.padding(32.dp),
        fontFamily = Handwriting,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        textAlign = TextAlign.Center,
        color = Color(0xFF5B4226),
    )
}

/** Bottom bar for the selected item. */
@Composable
private fun ItemActions(
    item: BoardItem,
    isCover: Boolean,
    onOpen: () -> Unit,
    onLink: () -> Unit,
    onPreview: () -> Unit,
    onBack: () -> Unit,
    onCover: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(color = Card, shape = RoundedCornerShape(10.dp), shadowElevation = 10.dp) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            when (item.type) {
                ItemType.NOTE -> Action(Icons.Filled.Edit, "Edit", onClick = onOpen)
                ItemType.VIDEO -> Action(Icons.Filled.PlayArrow, "Play", onClick = onOpen)
                ItemType.IMAGE -> Action(Icons.Filled.Search, "View", onClick = onOpen)
            }
            Action(Icons.Filled.KeyboardArrowDown, "To back", onClick = onBack)
            if (item.url != null) Action(Icons.AutoMirrored.Filled.ExitToApp, "Open link", onClick = onLink)
            if (item.url != null && item.file == null) Action(Icons.Filled.Refresh, "Get preview", onClick = onPreview)
            if (item.picture() != null) {
                Action(Icons.Filled.Star, if (isCover) "Is cover" else "Set cover", tint = if (isCover) PinRed else Ink, onClick = onCover)
            }
            Action(Icons.Filled.Delete, "Remove", onClick = onDelete)
        }
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, tint: Color = Ink, onClick: () -> Unit) {
    Column(
        Modifier
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Text(label, fontSize = 12.sp, color = tint, maxLines = 1)
    }
}

/** "+" button that fans out into a sticky note and a photo to pick from. */
@Composable
private fun AddMenu(open: Boolean, onToggle: () -> Unit, onNote: () -> Unit, onMedia: () -> Unit) {
    val turn by animateFloatAsState(if (open) 45f else 0f, label = "add")
    Column(horizontalAlignment = Alignment.End) {
        AnimatedVisibility(
            visible = open,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
        ) {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier
                        .rotate(3f)
                        .shadow(6.dp, RectangleShape)
                        .background(PhotoPaper)
                        .clickable(onClick = onMedia)
                        .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(width = 96.dp, height = 40.dp).background(Color(0xFF5B7B8C)))
                        Text("Photo / video", fontFamily = Handwriting, fontWeight = FontWeight.Bold, fontSize = 19.sp)
                    }
                }
                Box(
                    Modifier
                        .rotate(-3f)
                        .shadow(6.dp, RectangleShape)
                        .background(NoteColors[0])
                        .clickable(onClick = onNote)
                        .padding(horizontal = 22.dp, vertical = 16.dp),
                ) {
                    Text("Note", fontFamily = Handwriting, fontWeight = FontWeight.Bold, fontSize = 24.sp)
                }
                Spacer(Modifier.height(2.dp))
            }
        }
        FloatingActionButton(onClick = onToggle, containerColor = PinRed, contentColor = Color.White, shape = CircleShape) {
            Icon(Icons.Filled.Add, contentDescription = if (open) "Close" else "Pin something", modifier = Modifier.rotate(turn))
        }
    }
}

/** Zooms out to show the whole board. */
@Composable
private fun FrameButton(onClick: () -> Unit) {
    Surface(color = Card, shape = CircleShape, shadowElevation = 6.dp, onClick = onClick) {
        Canvas(Modifier.padding(13.dp).size(20.dp)) {
            val l = size.width * 0.34f
            val w = 2.dp.toPx()
            for ((cx, sx) in listOf(0f to 1f, size.width to -1f)) for ((cy, sy) in listOf(0f to 1f, size.height to -1f)) {
                drawLine(Ink, Offset(cx, cy), Offset(cx + sx * l, cy), w, StrokeCap.Round)
                drawLine(Ink, Offset(cx, cy), Offset(cx, cy + sy * l), w, StrokeCap.Round)
            }
        }
    }
}
