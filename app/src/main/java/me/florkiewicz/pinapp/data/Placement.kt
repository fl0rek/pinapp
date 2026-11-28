package me.florkiewicz.pinapp.data

import java.util.UUID
import kotlin.math.hypot
import kotlin.random.Random

/** Finds room on a board for new things, so nothing lands on top of what is already pinned. */
object Placement {
    private const val GAP = 18f
    private const val STEP = 36f
    private const val MAX_RINGS = 400

    /**
     * Centre for a [w]×[h] item that keeps [GAP] clear of everything in [occupied], as close to
     * ([nearX], [nearY]) as the search grid allows.
     */
    fun findFreeSpot(occupied: List<Bounds>, w: Float, h: Float, nearX: Float, nearY: Float): Pair<Float, Float> {
        fun free(cx: Float, cy: Float): Boolean {
            val candidate = Bounds(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2).inflate(GAP)
            return occupied.none { it.intersects(candidate) }
        }
        if (free(nearX, nearY)) return nearX to nearY

        for (ring in 1..MAX_RINGS) {
            var best: Pair<Float, Float>? = null
            var bestDistance = Float.MAX_VALUE
            fun consider(ix: Int, iy: Int) {
                val cx = nearX + ix * STEP
                val cy = nearY + iy * STEP
                val d = hypot(cx - nearX, cy - nearY)
                if (d < bestDistance && free(cx, cy)) {
                    bestDistance = d
                    best = cx to cy
                }
            }
            for (i in -ring..ring) {
                consider(i, -ring)
                consider(i, ring)
                consider(-ring, i)
                consider(ring, i)
            }
            best?.let { return it }
        }
        return nearX to nearY
    }

    /**
     * Turns [drafts] into board items, each in its own free spot. Without [near] they gather
     * around the middle of what is already on the board.
     */
    fun place(
        existing: List<BoardItem>,
        drafts: List<ItemDraft>,
        near: Pair<Float, Float>? = null,
        now: Long = System.currentTimeMillis(),
        random: Random = Random.Default,
    ): List<BoardItem> {
        val occupied = existing.map { it.bounds() }.toMutableList()
        val target = near ?: existing.contentBounds()?.let { it.centerX to it.centerY } ?: (0f to 0f)
        var z = existing.maxOfOrNull { it.z } ?: 0

        return drafts.mapIndexed { index, d ->
            val width = if (d.type == ItemType.NOTE && d.file == null) Geometry.NOTE_WIDTH else Geometry.MEDIA_WIDTH
            val height = Geometry.estimatedHeight(d.type, width, d.aspect, d.title, d.text, d.url != null, d.file != null)
            // Pinned by hand, so never perfectly straight.
            val rotation = random.nextFloat() * 7f - 3.5f
            val footprint = Bounds.ofRotated(0f, 0f, width, height, rotation)
            val (x, y) = findFreeSpot(occupied, footprint.width, footprint.height, target.first, target.second)
            BoardItem(
                id = UUID.randomUUID().toString(),
                type = d.type,
                x = x,
                y = y,
                width = width,
                rotation = rotation,
                z = ++z,
                file = d.file,
                thumb = d.thumb,
                aspect = d.aspect,
                title = d.title,
                text = d.text,
                url = d.url,
                color = d.color,
                createdAt = now + index,
            ).also { occupied += it.bounds() }
        }
    }
}
