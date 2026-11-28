package io.github.fl0rek.pinapp.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.IntSize
import io.github.fl0rek.pinapp.data.BoardItem
import io.github.fl0rek.pinapp.data.Geometry
import io.github.fl0rek.pinapp.data.contentBounds
import io.github.fl0rek.pinapp.data.estimatedHeight
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where an item is while it is being handled, before that is written back to the project. */
data class Held(val id: String, val x: Float, val y: Float, val width: Float, val rotation: Float) {
    fun matches(item: BoardItem) =
        item.x == x && item.y == y && item.width == width && item.rotation == rotation
}

sealed interface Hit {
    val item: BoardItem

    data class Body(override val item: BoardItem) : Hit
    data class Handle(override val item: BoardItem) : Hit
}

/**
 * Camera, selection and in-progress manipulation for one board.
 *
 * Screen px = board unit × density × [scale] + [offset].
 */
class BoardState {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    var viewport by mutableStateOf(IntSize.Zero)

    var selectedId by mutableStateOf<String?>(null)

    /** The item currently off the board, in the user's fingers. */
    var liftedId by mutableStateOf<String?>(null)
        private set

    /** Overrides the stored geometry of one item until the project catches up. */
    var held by mutableStateOf<Held?>(null)

    var density = 1f
    var items: List<BoardItem> = emptyList()
    var onCommit: (Held) -> Unit = {}
    var onHaptic: (HapticFeedbackType) -> Unit = {}

    /** Laid-out size of each item in px at zoom 1, recorded by the board layout. */
    val sizes = HashMap<String, IntSize>()

    private var resizeStart: Held? = null
    private var resizeGrip = Offset.Zero
    private var snapped = false

    val isManipulating get() = liftedId != null

    fun toBoard(screen: Offset) = (screen - offset) / (scale * density)

    private fun geometry(item: BoardItem): Held =
        held?.takeIf { it.id == item.id } ?: Held(item.id, item.x, item.y, item.width, item.rotation)

    private fun sizeOf(item: BoardItem, width: Float): Offset {
        val px = sizes[item.id]
        val height = if (px != null && px.width > 0) width * px.height / px.width else item.estimatedHeight()
        return Offset(width, height)
    }

    /** Topmost thing under a screen position: the selected item's turn handle, or an item. */
    fun hitTest(screen: Offset, handleRadiusPx: Float): Hit? {
        val p = toBoard(screen)
        items.firstOrNull { it.id == selectedId }?.let { selected ->
            val g = geometry(selected)
            val size = sizeOf(selected, g.width)
            val corner = Offset(g.x, g.y) + rotate(Offset(size.x / 2, size.y / 2), g.rotation)
            if ((corner - p).getDistance() * scale * density <= handleRadiusPx) return Hit.Handle(selected)
        }
        return items.sortedByDescending { it.z }.firstOrNull { item ->
            val g = geometry(item)
            val size = sizeOf(item, g.width)
            val local = rotate(p - Offset(g.x, g.y), -g.rotation)
            abs(local.x) <= size.x / 2 && abs(local.y) <= size.y / 2
        }?.let { Hit.Body(it) }
    }

    fun beginDrag(item: BoardItem) {
        if (selectedId != item.id) selectedId = null
        held = geometry(item)
        liftedId = item.id
        onHaptic(HapticFeedbackType.LongPress)
    }

    fun dragBy(screenDelta: Offset) {
        val h = held ?: return
        val d = screenDelta / (scale * density)
        held = h.copy(x = h.x + d.x, y = h.y + d.y)
    }

    fun beginResize(item: BoardItem, screen: Offset) {
        val g = geometry(item)
        held = g
        resizeStart = g
        resizeGrip = toBoard(screen) - Offset(g.x, g.y)
        snapped = g.rotation == 0f
        liftedId = item.id
        onHaptic(HapticFeedbackType.LongPress)
    }

    /** The corner handle both scales and turns: it follows the finger around the item's centre. */
    fun resizeTo(screen: Offset) {
        val start = resizeStart ?: return
        val grip = toBoard(screen) - Offset(start.x, start.y)
        val startLength = resizeGrip.getDistance()
        if (startLength < 1f) return

        val width = (start.width * grip.getDistance() / startLength).coerceIn(Geometry.MIN_WIDTH, Geometry.MAX_WIDTH)
        var rotation = start.rotation + Math.toDegrees(
            (atan2(grip.y, grip.x) - atan2(resizeGrip.y, resizeGrip.x)).toDouble(),
        ).toFloat()
        rotation = ((rotation + 180f).mod(360f)) - 180f

        // Straight is easy to hit and can be felt.
        val straight = abs(rotation) < SNAP_DEGREES
        if (straight) rotation = 0f
        if (straight && !snapped) onHaptic(HapticFeedbackType.SegmentTick)
        snapped = straight

        held = start.copy(width = width, rotation = rotation)
    }

    /** Puts the held item back down and hands its new geometry to [onCommit]. */
    fun release() {
        if (liftedId == null) return
        liftedId = null
        resizeStart = null
        onHaptic(HapticFeedbackType.GestureEnd)
        val h = held ?: return
        val item = items.firstOrNull { it.id == h.id }
        if (item == null || h.matches(item)) held = null else onCommit(h)
    }

    /** Drops the override once the project reflects it (or the item is gone). */
    fun reconcile() {
        val h = held ?: return
        if (isManipulating) return
        val item = items.firstOrNull { it.id == h.id }
        if (item == null || h.matches(item)) held = null
    }

    fun panBy(screenDelta: Offset) {
        offset += screenDelta
    }

    fun zoomBy(factor: Float, centroid: Offset) {
        val next = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
        offset = centroid - (centroid - offset) * (next / scale)
        scale = next
    }

    /** Frames everything on the board, or centres the origin when it is empty. */
    fun fit(items: List<BoardItem>) {
        if (viewport == IntSize.Zero) return
        val w = viewport.width.toFloat()
        val h = viewport.height.toFloat()
        val bounds = items.contentBounds()
        if (bounds == null) {
            scale = 1f
            offset = Offset(w / 2, h / 2)
            return
        }
        val margin = 48f
        scale = min(
            w / ((bounds.width + 2 * margin) * density),
            h / ((bounds.height + 2 * margin) * density),
        ).coerceIn(MIN_SCALE, 1f)
        offset = offsetCentredOn(bounds.centerX, bounds.centerY)
    }

    fun offsetCentredOn(x: Float, y: Float) = Offset(
        viewport.width / 2f - x * density * scale,
        viewport.height / 2f - y * density * scale,
    )

    /** Whether a board position sits comfortably inside the visible area. */
    fun isInView(x: Float, y: Float): Boolean {
        val sx = x * density * scale + offset.x
        val sy = y * density * scale + offset.y
        val mx = viewport.width * 0.15f
        val my = viewport.height * 0.15f
        return sx in mx..(viewport.width - mx) && sy in my..(viewport.height - my)
    }

    fun viewCentre(): Pair<Float, Float> {
        val c = toBoard(Offset(viewport.width / 2f, viewport.height / 2f))
        return c.x.roundToInt().toFloat() to c.y.roundToInt().toFloat()
    }

    companion object {
        const val MIN_SCALE = 0.15f
        const val MAX_SCALE = 4f
        private const val SNAP_DEGREES = 3f

        /** Clockwise on screen (y grows downwards), matching `graphicsLayer.rotationZ`. */
        fun rotate(v: Offset, degrees: Float): Offset {
            val r = Math.toRadians(degrees.toDouble())
            val c = cos(r).toFloat()
            val s = sin(r).toFloat()
            return Offset(v.x * c - v.y * s, v.x * s + v.y * c)
        }
    }
}
