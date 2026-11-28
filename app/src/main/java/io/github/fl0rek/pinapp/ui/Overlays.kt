package io.github.fl0rek.pinapp.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import io.github.fl0rek.pinapp.data.BoardItem
import io.github.fl0rek.pinapp.data.ItemType
import java.io.File

fun openLink(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { Toast.makeText(context, "No app can open this link", Toast.LENGTH_SHORT).show() }
}

/** Full-screen look at a picture (pinch to zoom, double-tap to reset) or playback of a video. */
@Composable
fun MediaViewer(item: BoardItem, mediaDir: File, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val file = item.file?.let { File(mediaDir, it) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Swallow touches so the board underneath stays put.
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center,
    ) {
        if (file != null && item.type == ItemType.VIDEO) {
            AndroidView(
                factory = { context ->
                    VideoView(context).apply {
                        setVideoPath(file.path)
                        setMediaController(MediaController(context).also { it.setAnchorView(this) })
                        setOnPreparedListener { start() }
                    }
                },
                onRelease = { it.stopPlayback() },
                modifier = Modifier.aspectRatio(if (item.aspect > 0f) item.aspect else 16f / 9f),
            )
        } else if (file != null) {
            var zoom by remember { mutableFloatStateOf(1f) }
            var pan by remember { mutableStateOf(Offset.Zero) }
            AsyncImage(
                model = file,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onDoubleTap = {
                            zoom = 1f
                            pan = Offset.Zero
                        })
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, panChange, zoomChange, _ ->
                            zoom = (zoom * zoomChange).coerceIn(1f, 8f)
                            pan = if (zoom == 1f) Offset.Zero else pan + panChange
                        }
                    }
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.x
                        translationY = pan.y
                    },
            )
        }
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(8.dp)
                .background(Color.Black.copy(alpha = 0.45f), CircleShape),
        ) {
            Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
        }
    }
}

/** A large sticky note to write on. Used for new notes and for editing pinned ones. */
@Composable
fun NoteEditor(
    item: BoardItem?,
    onDismiss: () -> Unit,
    onSave: (title: String, text: String, color: Int) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf(item?.title.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(item?.text.orEmpty()) }
    var color by rememberSaveable { mutableIntStateOf(item?.color ?: 0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (item == null) focus.requestFocus() }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .imePadding()
                .padding(24.dp)
                .fillMaxWidth()
                .shadow(16.dp, RectangleShape)
                .background(noteColor(color))
                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
        ) {
            val titleStyle = TextStyle(fontFamily = Handwriting, fontWeight = FontWeight.Bold, fontSize = 28.sp, color = Ink)
            val bodyStyle = TextStyle(fontFamily = Handwriting, fontSize = 25.sp, lineHeight = 29.sp, color = Ink)
            val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)

            BasicTextField(
                value = title,
                onValueChange = { title = it },
                textStyle = titleStyle,
                keyboardOptions = sentences,
                cursorBrush = SolidColor(Ink),
                maxLines = 3,
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { field ->
                    if (title.isEmpty()) Text("Title", style = titleStyle, color = Ink.copy(alpha = 0.3f))
                    field()
                },
            )
            Spacer(Modifier.size(8.dp))
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = bodyStyle,
                keyboardOptions = sentences,
                cursorBrush = SolidColor(Ink),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 150.dp, max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .focusRequester(focus),
                decorationBox = { field ->
                    if (text.isEmpty()) Text("Write something…", style = bodyStyle, color = Ink.copy(alpha = 0.3f))
                    field()
                },
            )
            item?.url?.let { url ->
                Text(
                    url,
                    color = InkBlue,
                    fontSize = 14.sp,
                    textDecoration = TextDecoration.Underline,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClickLabel = "Open link") { openLink(context, url) }
                        .padding(vertical = 10.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NoteColors.forEachIndexed { index, swatch ->
                    Box(
                        Modifier
                            .size(30.dp)
                            .shadow(2.dp, CircleShape)
                            .background(swatch, CircleShape)
                            .border(if (index == color.mod(NoteColors.size)) 2.dp else 0.5.dp, Ink.copy(alpha = if (index == color.mod(NoteColors.size)) 0.8f else 0.2f), CircleShape)
                            .clickable(onClickLabel = "Paper colour") { color = index },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Remove", color = Ink.copy(alpha = 0.7f)) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Cancel", color = Ink.copy(alpha = 0.7f)) }
                TextButton(onClick = { onSave(title.trim(), text.trim(), color) }) {
                    Text(if (item == null) "Pin it" else "Save", color = Ink, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
