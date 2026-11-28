package me.florkiewicz.pinapp.data

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/*
 * Board geometry is expressed in "board units": one unit is one dp at zoom 1.
 * An item's x/y is the centre of the item.
 */

@Serializable
enum class ItemType { IMAGE, VIDEO, NOTE }

@Serializable
data class BoardItem(
    val id: String,
    val type: ItemType,
    val x: Float,
    val y: Float,
    val width: Float,
    val rotation: Float = 0f,
    val z: Int = 0,
    /** Media file name inside the project's media directory. For a note: its link's preview picture. */
    val file: String? = null,
    /** Still frame for videos, also inside the media directory. */
    val thumb: String? = null,
    /** Width / height of the picture itself. */
    val aspect: Float = 1f,
    val title: String = "",
    val text: String = "",
    val url: String? = null,
    val color: Int = 0,
    val createdAt: Long = 0,
)

@Serializable
data class Project(
    val id: String,
    val title: String,
    val description: String = "",
    /** Manually chosen cover; falls back to the first picture on the board. */
    val coverItemId: String? = null,
    val createdAt: Long = 0,
    val updatedAt: Long = 0,
    val items: List<BoardItem> = emptyList(),
) {
    /** File name (in the media directory) of the picture representing this project, if any. */
    fun coverFileName(): String? {
        val chosen = items.firstOrNull { it.id == coverItemId }?.picture()
        return chosen ?: items.sortedBy { it.createdAt }.firstNotNullOfOrNull { it.picture() }
    }
}

/** The still picture that stands for an item: the photo, a video's frame, or a link's preview. */
fun BoardItem.picture(): String? = if (type == ItemType.VIDEO) thumb else file

/** What gets pinned, before it has a place on the board. */
data class ItemDraft(
    val type: ItemType,
    val file: String? = null,
    val thumb: String? = null,
    val aspect: Float = 1f,
    val title: String = "",
    val text: String = "",
    val url: String? = null,
    val color: Int = 0,
)

object Geometry {
    const val MEDIA_WIDTH = 220f
    const val NOTE_WIDTH = 200f
    const val MIN_WIDTH = 80f
    const val MAX_WIDTH = 900f

    /** Photo-paper frame, as fractions of the item width. */
    const val FRAME_SIDE = 0.05f
    const val FRAME_BOTTOM = 0.16f
    const val MIN_ASPECT = 0.4f
    const val MAX_ASPECT = 2.5f

    const val NOTE_MAX_LINES = 14
    const val CARD_TITLE_LINES = 2
    const val CARD_TEXT_LINES = 4
    const val NOTE_MIN_HEIGHT = 0.7f

    fun displayAspect(aspect: Float) =
        (if (aspect.isFinite() && aspect > 0f) aspect else 1f).coerceIn(MIN_ASPECT, MAX_ASPECT)

    fun mediaHeight(width: Float, aspect: Float): Float {
        val side = width * FRAME_SIDE
        return side + (width - 2 * side) / displayAspect(aspect) + width * FRAME_BOTTOM
    }

    /**
     * Notes size themselves to their text when drawn; this approximates the result well enough
     * to reserve room for a note before it has ever been laid out.
     */
    fun estimateNoteHeight(width: Float, title: String, text: String, hasUrl: Boolean, pictureAspect: Float? = null): Float {
        val perLine = max(6f, (width - 28f) / 8.5f)
        fun lines(s: String) = s.split('\n').sumOf { max(1, ceil(it.length / perLine).toInt()) }
        var h = 28f
        if (title.isNotBlank()) h += min(if (pictureAspect != null) CARD_TITLE_LINES else 3, lines(title)) * 26f
        if (text.isNotBlank()) h += min(if (pictureAspect != null) CARD_TEXT_LINES else NOTE_MAX_LINES, lines(text)) * 24f
        if (hasUrl) h += 20f
        // A link card is a picture with a caption; a plain note keeps its sticky-note shape.
        return if (pictureAspect != null) {
            h - 12f + width * FRAME_SIDE + (width - 2 * width * FRAME_SIDE) / displayAspect(pictureAspect)
        } else {
            max(h, width * NOTE_MIN_HEIGHT)
        }
    }

    fun estimatedHeight(
        type: ItemType, width: Float, aspect: Float, title: String, text: String, hasUrl: Boolean, hasPicture: Boolean,
    ) = if (type == ItemType.NOTE) {
        estimateNoteHeight(width, title, text, hasUrl, aspect.takeIf { hasPicture })
    } else {
        mediaHeight(width, aspect)
    }
}

fun BoardItem.estimatedHeight() =
    Geometry.estimatedHeight(type, width, aspect, title, text, url != null, file != null)

data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
    val width get() = right - left
    val height get() = bottom - top

    fun intersects(o: Bounds) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
    fun inflate(d: Float) = Bounds(left - d, top - d, right + d, bottom + d)
    fun union(o: Bounds) = Bounds(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))

    companion object {
        /** Axis-aligned box around a w×h rectangle centred on (cx, cy) and rotated by [degrees]. */
        fun ofRotated(cx: Float, cy: Float, w: Float, h: Float, degrees: Float): Bounds {
            val r = Math.toRadians(degrees.toDouble())
            val c = abs(cos(r)).toFloat()
            val s = abs(sin(r)).toFloat()
            val hw = (w * c + h * s) / 2
            val hh = (w * s + h * c) / 2
            return Bounds(cx - hw, cy - hh, cx + hw, cy + hh)
        }
    }
}

fun BoardItem.bounds() = Bounds.ofRotated(x, y, width, estimatedHeight(), rotation)

fun List<BoardItem>.contentBounds(): Bounds? =
    if (isEmpty()) null else map { it.bounds() }.reduce(Bounds::union)
