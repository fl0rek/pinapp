package me.florkiewicz.pinapp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import me.florkiewicz.pinapp.data.ItemDraft
import me.florkiewicz.pinapp.data.ItemType
import me.florkiewicz.pinapp.data.Repository
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Drives the real activity through list → board → select → drag and saves a picture of each
 * step under build/outputs/screens, so the look of the app can be checked without a device.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class ScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val repo: Repository
        get() = ApplicationProvider.getApplicationContext<PinApp>().repository

    private fun picture(projectId: String, name: String, w: Int, h: Int, from: Int, to: Int): ItemDraft {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), from, to, Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        val dir = repo.mediaDir(projectId).apply { mkdirs() }
        File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return ItemDraft(ItemType.IMAGE, file = name, aspect = w.toFloat() / h)
    }

    private fun settle() {
        repeat(8) {
            Thread.sleep(60)
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
        }
    }

    private fun shot(name: String) {
        settle()
        compose.onRoot().captureRoboImage("build/outputs/screens/$name.png")
    }

    @Test
    fun walkThrough() {
        compose.waitUntil(5_000) { repo.loaded.value }
        shot("1-empty")

        repo.createProject("Reading list", "Articles and links to get through this winter.")
        repo.createProject("Empty idea")
        val kitchen = repo.createProject(
            "Kitchen remodel",
            "Cabinet fronts, tiles and lighting ideas. Budget is tight so mostly looking at what can be repainted.",
        )
        repo.addItems(
            kitchen.id,
            listOf(
                picture(kitchen.id, "a.png", 600, 400, 0xFF3B6E8F.toInt(), 0xFFE8C07D.toInt()),
                picture(kitchen.id, "b.png", 400, 600, 0xFF7A9E7E.toInt(), 0xFFF2E3B3.toInt()),
                ItemDraft(ItemType.NOTE, text = "Ask Marta about the oak worktop offcuts"),
                picture(kitchen.id, "c.png", 500, 500, 0xFFB5523B.toInt(), 0xFFF6D8AE.toInt()),
                ItemDraft(ItemType.NOTE, title = "Handmade tiles", url = "https://example.com/tiles/zellige", color = 2),
                ItemDraft(ItemType.VIDEO, aspect = 16f / 9f),
                picture(kitchen.id, "mug.png", 368, 490, 0xFFD9C7A8.toInt(), 0xFF8C6B4A.toInt()).copy(
                    type = ItemType.NOTE,
                    title = "Handmade Sippy Travel Mug | Hand build pottery cup, Hand built pottery ideas",
                    text = "take a look!",
                    url = "https://pin.it/2dvpySKsR",
                ),
                ItemDraft(ItemType.NOTE, title = "Paint", text = "Farrow-ish green for lower cabinets\nwhite above\nbrass handles?", color = 1),
            ),
        )
        shot("2-projects")

        compose.onNodeWithText("Kitchen remodel").performClick()
        shot("3-board")

        // Tap the photo in the middle of the board to select it.
        val root = compose.onRoot().fetchSemanticsNode().size
        compose.onRoot().performTouchInput { click(Offset(root.width / 2f, root.height * 0.55f)) }
        shot("4-selected")

        // Drag whatever sits in the middle of the board and check that it moved in the project.
        val before = repo.project(kitchen.id)!!.items.associate { it.id to (it.x to it.y) }
        compose.onRoot().performTouchInput {
            swipe(Offset(root.width / 2f, root.height * 0.55f), Offset(root.width / 2f + 150f, root.height * 0.55f + 220f), 300)
        }
        settle()
        val after = repo.project(kitchen.id)!!.items.associate { it.id to (it.x to it.y) }
        val moved = after.filter { before[it.key] != it.value }
        assertEquals("exactly one item should have moved", 1, moved.size)
        shot("5-dragged")

        // Dragging bare cork pans the board without touching any item.
        compose.onRoot().performTouchInput {
            swipe(Offset(20f, root.height * 0.9f), Offset(200f, root.height * 0.8f), 300)
        }
        settle()
        assertEquals(after, repo.project(kitchen.id)!!.items.associate { it.id to (it.x to it.y) })
        shot("6-panned")
    }
}
