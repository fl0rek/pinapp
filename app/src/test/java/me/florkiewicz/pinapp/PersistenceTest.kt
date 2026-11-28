package me.florkiewicz.pinapp

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.florkiewicz.pinapp.data.ItemDraft
import me.florkiewicz.pinapp.data.ItemType
import me.florkiewicz.pinapp.data.Repository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** What is on disk must survive the app being restarted or updated. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PersistenceTest {
    private val app get() = ApplicationProvider.getApplicationContext<PinApp>()
    private val projectsDir get() = File(app.filesDir, "projects")

    /** A second repository over the same files, as after a process restart. */
    private fun restarted(): Repository = runBlocking {
        Repository(app, CoroutineScope(SupervisorJob() + Dispatchers.Default)).also { withTimeout(5_000) { it.awaitLoaded() } }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertTrue(what, condition())
    }

    @Test
    fun projectsSurviveARestart() {
        val repo = app.repository
        runBlocking { withTimeout(5_000) { repo.awaitLoaded() } }
        val project = repo.createProject("Garden", "Raised beds")
        repo.addItems(
            project.id,
            listOf(
                ItemDraft(ItemType.NOTE, title = "Seeds", text = "Order by March", color = 3),
                ItemDraft(ItemType.NOTE, url = "https://example.com/beds"),
            ),
        )
        val moved = repo.project(project.id)!!.items.first()
        repo.updateItem(project.id, moved.id) { it.copy(x = 321f, y = -45f, rotation = 12f) }
        val expected = repo.project(project.id)!!

        val file = File(File(projectsDir, project.id), "project.json")
        waitFor("project written to disk") { file.isFile && file.readText().contains("321") }

        assertEquals(listOf(expected), restarted().projects.value)
    }

    @Test
    fun deletedProjectsStayDeleted() {
        val repo = app.repository
        runBlocking { withTimeout(5_000) { repo.awaitLoaded() } }
        val keep = repo.createProject("Keep")
        val drop = repo.createProject("Drop")
        waitFor("both written") { File(projectsDir, "${keep.id}/project.json").isFile && File(projectsDir, "${drop.id}/project.json").isFile }
        repo.deleteProject(drop.id)
        waitFor("folder removed") { !File(projectsDir, drop.id).exists() }
        assertEquals(listOf("Keep"), restarted().projects.value.map { it.title })
    }

    /**
     * A project file exactly as version 0.1.0 wrote it (fields left at their defaults are
     * omitted). Newer versions must keep reading it; a field they do not know is ignored.
     */
    @Test
    fun readsProjectsWrittenByTheFirstRelease() {
        val dir = File(projectsDir, "8d1f0c0e-0000-4000-8000-000000000001").apply { mkdirs() }
        File(dir, "project.json").writeText(
            """{"id":"8d1f0c0e-0000-4000-8000-000000000001","title":"Kitchen remodel","description":"Tiles",""" +
                """"coverItemId":"i2","createdAt":1795900000000,"updatedAt":1795900005000,"someFutureField":true,"items":[""" +
                """{"id":"i1","type":"NOTE","x":0.0,"y":0.0,"width":200.0,"rotation":-2.5,"z":1,"text":"Ask about worktops","createdAt":1795900001000},""" +
                """{"id":"i2","type":"IMAGE","x":236.0,"y":0.0,"width":220.0,"rotation":1.25,"z":2,"file":"a.jpg","aspect":1.5,"createdAt":1795900002000},""" +
                """{"id":"i3","type":"VIDEO","x":0.0,"y":250.0,"width":220.0,"z":3,"file":"b.mp4","thumb":"b_thumb.jpg","aspect":1.7777778,"createdAt":1795900003000},""" +
                """{"id":"i4","type":"NOTE","x":-236.0,"y":0.0,"width":200.0,"z":4,"title":"Tiles","url":"https://example.com/t","color":2,"createdAt":1795900004000}]}""",
        )
        val project = restarted().projects.value.single()
        assertEquals("Kitchen remodel", project.title)
        assertEquals("Tiles", project.description)
        assertEquals("i2", project.coverItemId)
        assertEquals("a.jpg", project.coverFileName())
        assertEquals(listOf("i1", "i2", "i3", "i4"), project.items.map { it.id })
        assertEquals(ItemType.VIDEO, project.items[2].type)
        assertEquals("b_thumb.jpg", project.items[2].thumb)
        assertEquals("https://example.com/t", project.items[3].url)
        assertEquals(-2.5f, project.items[0].rotation)
    }
}
