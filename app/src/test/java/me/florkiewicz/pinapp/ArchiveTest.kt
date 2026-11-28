package me.florkiewicz.pinapp

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import me.florkiewicz.pinapp.data.ItemDraft
import me.florkiewicz.pinapp.data.ItemType
import me.florkiewicz.pinapp.data.Project
import me.florkiewicz.pinapp.data.Repository
import me.florkiewicz.pinapp.ui.exportFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-420dpi")
class ArchiveTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<PinApp>()
    private val repo: Repository get() = app.repository

    private fun loaded() {
        val deadline = System.currentTimeMillis() + 5_000
        while (!repo.loaded.value && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue(repo.loaded.value)
    }

    private fun sampleProject(): Project {
        val project = repo.createProject("Trip: Lisbon/Porto?", "Places to see")
        val media = repo.mediaDir(project.id).apply { mkdirs() }
        val bitmap = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF3B6E8F.toInt()) }
        File(media, "tram.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        repo.addItems(
            project.id,
            listOf(
                ItemDraft(ItemType.IMAGE, file = "tram.png", aspect = 1.5f),
                ItemDraft(ItemType.NOTE, title = "Pastéis", text = "Try the ones in Belém", color = 1),
                ItemDraft(ItemType.NOTE, title = "Tickets", url = "https://example.com/tickets"),
            ),
        )
        return repo.project(project.id)!!
    }

    private fun export(project: Project): File {
        val file = File(app.cacheDir, "export-${project.id}.zip")
        assertTrue(runBlocking { repo.exportProject(project.id, Uri.fromFile(file)) })
        return file
    }

    private fun zip(name: String, entries: Map<String, ByteArray>): Uri {
        val file = File(app.cacheDir, name)
        ZipOutputStream(file.outputStream()).use { zip ->
            entries.forEach { (path, bytes) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return Uri.fromFile(file)
    }

    @Test
    fun exportHoldsProjectAndItsMedia() {
        loaded()
        val file = export(sampleProject())
        val names = ZipFile(file).use { zip -> zip.entries().toList().map { it.name } }
        assertEquals(listOf("project.json", "media/tram.png"), names)
    }

    @Test
    fun importedCopyMatchesTheOriginal() {
        loaded()
        val original = sampleProject()
        val staged = runBlocking { repo.stageImport(Uri.fromFile(export(original))) }!!
        assertEquals(original.items, staged.project.items)
        assertEquals(1, repo.projects.value.size)

        val copy = runBlocking { repo.commitImport(staged) }
        assertNotEquals(original.id, copy.id)
        assertEquals(original.title, copy.title)
        assertEquals(original.description, copy.description)
        assertEquals(original.items, copy.items)
        assertEquals(2, repo.projects.value.size)
        assertEquals(
            File(repo.mediaDir(original.id), "tram.png").readBytes().toList(),
            File(repo.mediaDir(copy.id), "tram.png").readBytes().toList(),
        )
        assertFalse(staged.dir.exists())
    }

    @Test
    fun otherZipsAreRefused() {
        loaded()
        assertNull(runBlocking { repo.stageImport(zip("photos.zip", mapOf("a.txt" to "hello".toByteArray()))) })
        assertNull(runBlocking { repo.stageImport(zip("broken.zip", mapOf("project.json" to "{ nope".toByteArray()))) })
        assertNull(runBlocking { repo.stageImport(Uri.fromFile(File(app.cacheDir, "missing.zip"))) })
    }

    @Test
    fun archiveCannotReachOutsideItsFolder() {
        loaded()
        val json = """{"id":"x","title":"Sneaky","items":[
            {"id":"a","type":"IMAGE","x":0,"y":0,"width":200,"file":"../../../escape.png"},
            {"id":"b","type":"IMAGE","x":0,"y":0,"width":99999,"file":"ok.png"},
            {"id":"c","type":"NOTE","x":0,"y":0,"width":200,"text":"hi"}]}"""
        val uri = zip(
            "sneaky.zip",
            mapOf(
                "project.json" to json.toByteArray(),
                "media/../../../escape.png" to byteArrayOf(1),
                "../escape2.png" to byteArrayOf(1),
                "media/ok.png" to byteArrayOf(1),
            ),
        )
        val staged = runBlocking { repo.stageImport(uri) }!!
        assertEquals(listOf("b", "c"), staged.project.items.map { it.id })
        assertEquals(900f, staged.project.items.first().width)
        assertEquals(listOf("ok.png"), staged.mediaDir.list()!!.toList())
        val everything = app.cacheDir.parentFile!!.walkTopDown().map { it.name }.toList()
        assertFalse(everything.any { it.startsWith("escape") })
    }

    @Test
    fun exportFileNamesAreSafe() {
        assertEquals("Trip  Lisbon Porto.zip", exportFileName("Trip: Lisbon/Porto?"))
        assertEquals("board.zip", exportFileName(" / "))
    }

    /** Opens an exported zip the way a file manager would and imports it from the preview. */
    @Test
    fun openingAZipShowsThePreviewAndImports() {
        loaded()
        val original = sampleProject()
        val intent = Intent(Intent.ACTION_VIEW, Uri.fromFile(export(original)), app, ImportActivity::class.java)
        ActivityScenario.launch<ImportActivity>(intent).use {
            compose.waitUntil(10_000) {
                Thread.sleep(50)
                shadowOf(Looper.getMainLooper()).idle()
                compose.onAllNodes(androidx.compose.ui.test.hasText("Import project")).fetchSemanticsNodes().isNotEmpty()
            }
            repeat(6) {
                Thread.sleep(60)
                shadowOf(Looper.getMainLooper()).idle()
                compose.waitForIdle()
            }
            compose.onRoot().captureRoboImage("build/outputs/screens/7-import-preview.png")
            assertEquals(1, repo.projects.value.size)

            compose.onNodeWithText("Import project").performClick()
            val deadline = System.currentTimeMillis() + 5_000
            while (repo.projects.value.size < 2 && System.currentTimeMillis() < deadline) {
                Thread.sleep(30)
                shadowOf(Looper.getMainLooper()).idle()
            }
        }
        assertEquals(2, repo.projects.value.size)
        val copy = repo.projects.value.first { it.id != original.id }
        assertEquals(original.items, copy.items)
        assertNotNull(shadowOf(app).nextStartedActivity)
    }
}
