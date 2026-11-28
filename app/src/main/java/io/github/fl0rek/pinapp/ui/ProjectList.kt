package io.github.fl0rek.pinapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import io.github.fl0rek.pinapp.data.Project
import java.io.File

/** The list of projects, shared by the main screen and the "pin to…" picker. */
@Composable
fun ProjectList(
    projects: List<Project>,
    mediaDir: (String) -> File,
    onPick: (Project) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onNew: (() -> Unit)? = null,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (onNew != null) {
            item(key = "new") { NewProjectCard(onNew) }
        }
        items(projects, key = { it.id }) { project ->
            ProjectCard(
                project = project,
                cover = project.coverFileName()?.let { File(mediaDir(project.id), it) },
                onClick = { onPick(project) },
                modifier = Modifier.animateItem(),
            )
        }
    }
}

@Composable
private fun ProjectCard(project: Project, cover: File?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(6.dp),
        color = Card,
        shadowElevation = 3.dp,
        onClick = onClick,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            ProjectIcon(project, cover)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    project.title,
                    fontFamily = Handwriting,
                    fontWeight = FontWeight.Bold,
                    fontSize = 26.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (project.description.isNotBlank()) {
                    Text(
                        project.description,
                        color = InkSoft,
                        fontSize = 14.sp,
                        lineHeight = 19.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                val count = project.items.size
                Text(
                    if (count == 0) "Empty board" else if (count == 1) "1 pin" else "$count pins",
                    color = InkSoft.copy(alpha = 0.75f),
                    fontSize = 12.sp,
                )
            }
        }
    }
}

/** A tiny pinned photo if the project has pictures, otherwise a sticky note with its initial. */
@Composable
private fun ProjectIcon(project: Project, cover: File?) {
    val seed = project.id.hashCode()
    val tilt = (seed.mod(9) - 4).toFloat()
    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
        if (cover != null) {
            Box(
                Modifier
                    .rotate(tilt)
                    .shadow(3.dp, RectangleShape)
                    .background(PhotoPaper)
                    .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 11.dp),
            ) {
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(50.dp, 44.dp).background(PaperShade),
                )
            }
        } else {
            Box(
                Modifier
                    .rotate(tilt)
                    .shadow(3.dp, RectangleShape)
                    .size(54.dp)
                    .background(noteColor(seed)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    project.title.trim().take(1).uppercase().ifEmpty { "?" },
                    fontFamily = Handwriting,
                    fontWeight = FontWeight.Bold,
                    fontSize = 32.sp,
                )
            }
        }
    }
}

@Composable
private fun NewProjectCard(onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(6.dp),
        color = PaperShade,
        onClick = onClick,
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = PinRed, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.width(16.dp))
            Text("New project", fontFamily = Handwriting, fontWeight = FontWeight.Bold, fontSize = 26.sp)
        }
    }
}

/** Create or edit a project's title and description. */
@Composable
fun ProjectDialog(
    heading: String,
    confirmLabel: String,
    initialTitle: String = "",
    initialDescription: String = "",
    onDismiss: () -> Unit,
    onConfirm: (title: String, description: String) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var description by rememberSaveable { mutableStateOf(initialDescription) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Card,
        title = { Text(heading, fontFamily = Handwriting, fontWeight = FontWeight.Bold, fontSize = 30.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    minLines = 3,
                    maxLines = 8,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = { onConfirm(title, description) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
