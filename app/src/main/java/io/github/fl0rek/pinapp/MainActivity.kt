package io.github.fl0rek.pinapp

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.statusBarsPadding
import io.github.fl0rek.pinapp.data.Project
import io.github.fl0rek.pinapp.data.Repository
import io.github.fl0rek.pinapp.ui.BoardScreen
import io.github.fl0rek.pinapp.ui.Handwriting
import io.github.fl0rek.pinapp.ui.InkSoft
import io.github.fl0rek.pinapp.ui.Paper
import io.github.fl0rek.pinapp.ui.PinRed
import io.github.fl0rek.pinapp.ui.PinTheme
import io.github.fl0rek.pinapp.ui.ProjectDialog
import io.github.fl0rek.pinapp.ui.ProjectList

class MainActivity : ComponentActivity() {
    /** A project asked for from outside (launcher shortcut), waiting to be opened. */
    private var requested by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requested = intent.getStringExtra(ShareTargets.EXTRA_PROJECT_ID)
        setContent {
            PinTheme {
                App(repository, requested, onRequestHandled = { requested = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(ShareTargets.EXTRA_PROJECT_ID)?.let { requested = it }
    }
}

@Composable
private fun App(repo: Repository, requested: String?, onRequestHandled: () -> Unit) {
    val projects by repo.projects.collectAsState()
    val loaded by repo.loaded.collectAsState()
    var openId by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(requested) {
        if (requested != null) {
            openId = requested
            onRequestHandled()
        }
    }

    val open = projects.firstOrNull { it.id == openId }
    LaunchedEffect(loaded, open == null) {
        // The open project no longer exists (deleted, or a stale shortcut).
        if (loaded && openId != null && open == null) openId = null
    }

    AnimatedContent(
        targetState = open?.id,
        transitionSpec = { (fadeIn() + scaleIn(initialScale = 0.96f)) togetherWith fadeOut() },
        label = "screen",
    ) { id ->
        val project = projects.firstOrNull { it.id == id }
        if (project != null) {
            BoardScreen(
                project = project,
                repo = repo,
                onBack = { openId = null },
                onDelete = {
                    openId = null
                    repo.deleteProject(project.id)
                },
            )
            BackHandler { openId = null }
        } else {
            ProjectsScreen(projects, loaded, repo, onOpen = { openId = it.id })
        }
    }
}

@Composable
private fun ProjectsScreen(projects: List<Project>, loaded: Boolean, repo: Repository, onOpen: (Project) -> Unit) {
    var creating by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        containerColor = Paper,
        topBar = {
            Text(
                "PinApp",
                fontFamily = Handwriting,
                fontWeight = FontWeight.Bold,
                fontSize = 44.sp,
                modifier = Modifier.statusBarsPadding().padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                containerColor = PinRed,
                contentColor = ComposeColor.White,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New project") },
            )
        },
    ) { padding ->
        if (loaded && projects.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(40.dp), contentAlignment = Alignment.Center) {
                Text(
                    "No projects yet.\nStart one here, or share a photo, video, link or text to PinApp from any app.",
                    fontFamily = Handwriting,
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
                    textAlign = TextAlign.Center,
                    color = InkSoft,
                )
            }
        } else {
            ProjectList(
                projects = projects,
                mediaDir = repo::mediaDir,
                onPick = onOpen,
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            )
        }
    }

    if (creating) {
        ProjectDialog(
            heading = "New project",
            confirmLabel = "Create",
            onDismiss = { creating = false },
            onConfirm = { title, description ->
                creating = false
                onOpen(repo.createProject(title, description))
            },
        )
    }
}
