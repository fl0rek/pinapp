package io.github.fl0rek.pinapp

import io.github.fl0rek.pinapp.data.Bounds
import io.github.fl0rek.pinapp.data.ItemDraft
import io.github.fl0rek.pinapp.data.ItemType
import io.github.fl0rek.pinapp.data.Placement
import io.github.fl0rek.pinapp.data.SharedText
import io.github.fl0rek.pinapp.data.bounds
import io.github.fl0rek.pinapp.data.contentBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class PlacementTest {
    private fun photo(aspect: Float = 1.5f) = ItemDraft(ItemType.IMAGE, file = "a.jpg", aspect = aspect)

    @Test
    fun firstItemLandsOnTheOrigin() {
        val item = Placement.place(emptyList(), listOf(photo())).single()
        assertEquals(0f, item.x)
        assertEquals(0f, item.y)
    }

    @Test
    fun manyItemsNeverOverlap() {
        val random = Random(1)
        var board = Placement.place(emptyList(), List(5) { photo(0.5f + it * 0.4f) }, random = random)
        repeat(40) { i ->
            val draft = if (i % 3 == 0) ItemDraft(ItemType.NOTE, text = "note ".repeat(i + 1)) else photo(0.6f + (i % 5) * 0.3f)
            board = board + Placement.place(board, listOf(draft), random = random)
        }
        assertEquals(45, board.size)
        for (a in board.indices) for (b in a + 1 until board.size) {
            assertFalse("items $a and $b overlap", board[a].bounds().intersects(board[b].bounds()))
        }
    }

    @Test
    fun boardStaysCompact() {
        val board = Placement.place(emptyList(), List(30) { photo() }, random = Random(2))
        val bounds = board.contentBounds()!!
        // 30 photos of roughly 220x200 fit in a block far smaller than a single long row.
        assertTrue("width ${bounds.width}", bounds.width < 2200f)
        assertTrue("height ${bounds.height}", bounds.height < 2200f)
    }

    @Test
    fun newItemsStackAboveOldOnes() {
        val first = Placement.place(emptyList(), listOf(photo()))
        val second = Placement.place(first, listOf(photo()))
        assertTrue(second.single().z > first.single().z)
    }

    @Test
    fun respectsRequestedNeighbourhood() {
        val board = Placement.place(emptyList(), listOf(photo()))
        val (x, y) = Placement.findFreeSpot(board.map { it.bounds() }, 100f, 100f, 2000f, -500f)
        assertEquals(2000f, x)
        assertEquals(-500f, y)
    }

    @Test
    fun rotatedBoundsGrow() {
        val straight = Bounds.ofRotated(0f, 0f, 200f, 100f, 0f)
        val turned = Bounds.ofRotated(0f, 0f, 200f, 100f, 90f)
        assertEquals(200f, straight.width, 0.01f)
        assertEquals(100f, turned.width, 0.01f)
        assertEquals(200f, turned.height, 0.01f)
    }

    @Test
    fun bareLinkBecomesLinkNote() {
        val draft = SharedText.toDraft("https://example.com/a/b?c=1", "Example page")!!
        assertEquals("https://example.com/a/b?c=1", draft.url)
        assertEquals("Example page", draft.title)
        assertEquals("", draft.text)
        assertEquals("example.com", SharedText.host(draft.url!!))
    }

    @Test
    fun textWithLinkKeepsTextAndFindsLink() {
        val draft = SharedText.toDraft("Look at this: https://www.example.com/x.", null)!!
        assertEquals("https://www.example.com/x", draft.url)
        assertEquals("Look at this: https://www.example.com/x.", draft.text)
    }

    @Test
    fun plainTextIsAPlainNote() {
        val draft = SharedText.toDraft("  remember the milk  ", "remember the milk")!!
        assertNull(draft.url)
        assertEquals("remember the milk", draft.text)
        assertEquals("", draft.title)
        assertNull(SharedText.toDraft("   ", null))
    }
}
