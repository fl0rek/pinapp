package me.florkiewicz.pinapp

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import me.florkiewicz.pinapp.data.Project
import me.florkiewicz.pinapp.data.SharedText
import me.florkiewicz.pinapp.ui.Handwriting
import me.florkiewicz.pinapp.ui.InkSoft
import me.florkiewicz.pinapp.ui.Paper
import me.florkiewicz.pinapp.ui.PinRed
import me.florkiewicz.pinapp.ui.PinTheme
import me.florkiewicz.pinapp.ui.ProjectDialog
import me.florkiewicz.pinapp.ui.ProjectList
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What another app handed over through the share sheet. */
data class SharePayload(val uris: List<Uri>, val text: String?, val subject: String?, val mime: String?) {
    val isEmpty get() = uris.isEmpty() && text.isNullOrBlank()

    fun summary(): String = when {
        uris.size > 1 -> "${uris.size} items"
        uris.size == 1 -> when {
            mime?.startsWith("video/") == true -> "1 video"
            mime?.startsWith("image/") == true -> "1 picture"
            else -> "1 item"
        }
        else -> text.orEmpty().let { t -> if (SharedText.firstUrl(t) == t.trim()) SharedText.host(t.trim()) else t.trim() }
    }

    companion object {
        fun from(intent: Intent): SharePayload {
            val uris = when (intent.action) {
                Intent.ACTION_SEND ->
                    listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
                Intent.ACTION_SEND_MULTIPLE ->
                    IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else -> emptyList()
            }
            return SharePayload(
                uris = uris,
                text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() },
                subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() },
                mime = intent.type,
            )
        }
    }
}

/**
 * Receives shares. Shows the same project list as the main screen (plus "new project"); picking
 * one pins the shared content into free space on that board. Shares aimed at a project straight
 * from the share sheet skip the list.
 */
class ShareActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var pinning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        super.onCreate(savedInstanceState)

        val payload = SharePayload.from(intent)
        if (payload.isEmpty) {
            Toast.makeText(this, "Nothing to pin", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        // Shared directly to one of the projects offered in the share sheet.
        intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID)?.let { target ->
            busy = true
            lifecycleScope.launch {
                repository.awaitLoaded()
                val project = repository.project(target)
                if (project != null) pin(payload, project) else busy = false
            }
        }

        setContent {
            PinTheme {
                val projects by repository.projects.collectAsState()
                val loaded by repository.loaded.collectAsState()
                var creating by rememberSaveable { mutableStateOf(false) }

                Scaffold(
                    containerColor = Paper,
                    topBar = {
                        Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp)) {
                            Text("Pin to…", fontFamily = Handwriting, fontWeight = FontWeight.Bold, fontSize = 40.sp)
                            Text(payload.summary(), color = InkSoft, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    },
                ) { padding ->
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        if (loaded) {
                            ProjectList(
                                projects = projects,
                                mediaDir = repository::mediaDir,
                                onPick = { pin(payload, it) },
                                onNew = { creating = true },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        if (busy) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(Paper.copy(alpha = 0.8f))
                                    .clickable(remember { MutableInteractionSource() }, indication = null) {},
                                contentAlignment = Alignment.Center,
                            ) { CircularProgressIndicator(color = PinRed) }
                        }
                    }
                }

                if (creating) {
                    ProjectDialog(
                        heading = "New project",
                        confirmLabel = "Create & pin",
                        initialTitle = payload.subject.orEmpty().take(60),
                        onDismiss = { creating = false },
                        onConfirm = { title, description ->
                            creating = false
                            pin(payload, repository.createProject(title, description))
                        },
                    )
                }
            }
        }
    }

    private fun pin(payload: SharePayload, project: Project) {
        if (pinning) return
        pinning = true
        busy = true
        lifecycleScope.launch {
            // Access to the shared files lasts only as long as this activity, so stay until copied.
            val added = withContext(NonCancellable) {
                repository.importShared(project.id, payload.uris, payload.mime, payload.text, payload.subject)
            }
            val problem = repository.lastPreviewProblem
            val message = when {
                added.isEmpty() -> "PinApp can't pin this kind of content"
                problem != null -> "Pinned to ${project.title}, without a preview: $problem"
                else -> "Pinned to ${project.title}"
            }
            Toast.makeText(applicationContext, message, if (problem != null) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
