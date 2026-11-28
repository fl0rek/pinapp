package me.florkiewicz.pinapp

import me.florkiewicz.pinapp.data.Bounds
import me.florkiewicz.pinapp.data.ItemDraft
import me.florkiewicz.pinapp.data.ItemType
import me.florkiewicz.pinapp.data.LinkPreview
import me.florkiewicz.pinapp.data.Placement
import me.florkiewicz.pinapp.data.SharedText
import me.florkiewicz.pinapp.data.bounds
import me.florkiewicz.pinapp.data.contentBounds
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
        assertEquals("Look at this:", draft.text)
    }

    @Test
    fun linkSharedWithASingleSlashIsRepaired() {
        val draft = SharedText.toDraft("take a look! https:/pin.it/2dvpySKsR", null)!!
        assertEquals("https://pin.it/2dvpySKsR", draft.url)
        assertEquals("take a look!", draft.text)
        assertEquals("pin.it", SharedText.host(draft.url!!))
        assertNull(SharedText.firstUrl("see https:// nothing"))
    }

    @Test
    fun readsPreviewTagsFromAPage() {
        val html = """<html><head><title>Fallback &amp; title</title>
            <meta content="Handmade Mug | Hand built &quot;pottery&quot; &#39;ideas&#39;" data-app="true" name="og:title" property="og:title"/>
            <meta content="https://i.example.com/736x/21/03/mug.jpg" data-app="true" name="og:image" property="og:image"/>
            <meta property='twitter:image' content='https://i.example.com/other.jpg'>
            </head><body>"""
        val meta = LinkPreview.parse(html, "https://www.example.com/pin/1/")
        assertEquals("Handmade Mug | Hand built \"pottery\" 'ideas'", meta.title)
        assertEquals("https://i.example.com/736x/21/03/mug.jpg", meta.image)

        val plain = LinkPreview.parse("""<title>Fallback &amp; title</title><meta name="twitter:image" content="/img/a b.png">""", "https://example.com/x/y")
        assertEquals("Fallback & title", plain.title)
        assertEquals("https://example.com/img/a%20b.png", plain.image)

        assertNull(LinkPreview.parse("<p>nothing here</p>", "https://example.com").image)
    }

    @Test
    fun linkCardsReserveRoomForTheirPicture() {
        val plain = Placement.place(emptyList(), listOf(ItemDraft(ItemType.NOTE, title = "Mug", url = "https://e.com"))).single()
        val card = Placement.place(emptyList(), listOf(ItemDraft(ItemType.NOTE, title = "Mug", url = "https://e.com", file = "p.jpg", aspect = 0.75f))).single()
        assertTrue(card.width > plain.width)
        assertTrue(card.bounds().height > 220f / 0.75f * 0.85f)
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
