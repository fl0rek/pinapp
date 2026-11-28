package me.florkiewicz.pinapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import me.florkiewicz.pinapp.data.Project
import java.io.File

/**
 * A look at an exported board before it becomes a project: it can be panned and zoomed but not
 * changed, with the choice to import it or leave.
 */
@Composable
fun ImportPreview(project: Project, mediaDir: File, importing: Boolean, onImport: () -> Unit, onCancel: () -> Unit) {
    val density = LocalDensity.current.density
    val state = remember(project) { BoardState() }
    SideEffect { state.density = density }
    LaunchedEffect(state.viewport) {
        if (state.viewport != IntSize.Zero) state.fit(project.items)
    }

    Column(Modifier.fillMaxSize().background(Cork)) {
        Surface(color = Paper, shadowElevation = 8.dp, modifier = Modifier.fillMaxWidth().zIndex(1f)) {
            Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 10.dp)) {
                Text("Board from a file", color = InkSoft, fontSize = 13.sp)
                Text(
                    project.title.ifBlank { "Untitled" },
                    fontFamily = Handwriting,
                    fontWeight = FontWeight.Bold,
                    fontSize = 30.sp,
                    lineHeight = 34.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (project.description.isNotBlank()) {
                    Text(
                        project.description,
                        color = InkSoft,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            BoardCanvas(items = project.items, state = state, mediaDir = mediaDir, onTap = {}, interactive = false)
            if (project.items.isEmpty()) {
                Text(
                    "This board is empty.",
                    modifier = Modifier.align(Alignment.Center),
                    fontFamily = Handwriting,
                    fontSize = 26.sp,
                    color = Color(0xFF5B4226),
                )
            }
        }

        Surface(color = Paper, shadowElevation = 12.dp, modifier = Modifier.fillMaxWidth().zIndex(1f)) {
            Row(
                Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val count = project.items.size
                Text(
                    if (count == 1) "1 pin" else "$count pins",
                    color = InkSoft,
                    fontSize = 14.sp,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                TextButton(onClick = onCancel, enabled = !importing) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onImport, enabled = !importing) {
                    if (importing) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Import project")
                }
            }
        }
    }
}

/** Shown while the file is being read, and when it turns out not to be a board. */
@Composable
fun ImportMessage(failed: Boolean, onClose: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Paper).padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        if (failed) {
            Text(
                "This zip file isn't a board exported from PinApp, so there is nothing to import.",
                fontFamily = Handwriting,
                fontSize = 26.sp,
                lineHeight = 32.sp,
                textAlign = TextAlign.Center,
                color = InkSoft,
            )
            Spacer(Modifier.size(16.dp))
            TextButton(onClick = onClose) { Text("Close") }
        } else {
            CircularProgressIndicator(color = PinRed)
            Spacer(Modifier.size(16.dp))
            Text("Opening…", color = InkSoft)
        }
    }
}
