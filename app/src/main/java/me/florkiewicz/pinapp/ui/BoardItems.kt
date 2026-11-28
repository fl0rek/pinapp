package me.florkiewicz.pinapp.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import me.florkiewicz.pinapp.data.BoardItem
import me.florkiewicz.pinapp.data.Geometry
import me.florkiewicz.pinapp.data.ItemType
import me.florkiewicz.pinapp.data.SharedText
import java.io.File

/**
 * One thing pinned to the board. Lifting it (while dragged or turned) makes it grow slightly,
 * throw a deeper shadow and lose its pin; letting go springs it back onto the cork.
 */
@Composable
fun BoardItemView(
    item: BoardItem,
    mediaDir: File,
    lifted: Boolean,
    selected: Boolean,
    cameraScale: () -> Float,
) {
    val lift by animateFloatAsState(
        targetValue = if (lifted) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = 420f),
        label = "lift",
    )
    // Things that were pinned moments ago drop onto the board.
    val landing = remember(item.id) {
        Animatable(if (System.currentTimeMillis() - item.createdAt < 4_000) 1f else 0f)
    }
    LaunchedEffect(item.id) {
        landing.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow))
    }
    val elevation = (3f + 15f * lift.coerceIn(0f, 1.2f) + 10f * landing.value.coerceIn(0f, 1f)).dp

    Box(
        Modifier
            .width(item.width.dp)
            .graphicsLayer {
                rotationZ = item.rotation + 1.5f * lift
                val s = 1f + 0.06f * lift + 0.3f * landing.value
                scaleX = s
                scaleY = s
            },
    ) {
        if (item.type == ItemType.NOTE && item.file != null) {
            LinkCard(item, mediaDir, elevation)
            Pin(PinColors[item.id.hashCode().mod(PinColors.size)], alpha = { 1f - lift.coerceIn(0f, 1f) })
        } else if (item.type == ItemType.NOTE) {
            StickyNote(item, elevation)
            Tape()
        } else {
            Photo(item, mediaDir, elevation)
            Pin(PinColors[item.id.hashCode().mod(PinColors.size)], alpha = { 1f - lift.coerceIn(0f, 1f) })
        }
        if (selected) {
            Box(Modifier.matchParentSize().border(2.dp, PinRed.copy(alpha = 0.9f)))
            TurnHandle(cameraScale)
        }
    }
}

/** A print on photo paper: thin border, thicker along the bottom. */
@Composable
private fun Photo(item: BoardItem, mediaDir: File, elevation: Dp) {
    val side = (item.width * Geometry.FRAME_SIDE).dp
    val picture = (if (item.type == ItemType.VIDEO) item.thumb else item.file)?.let { File(mediaDir, it) }
    Box(
        Modifier
            .fillMaxWidth()
            .shadow(elevation, RoundedCornerShape(2.dp))
            .background(Brush.verticalGradient(listOf(PhotoPaper, Color(0xFFF1EDE4))))
            .padding(start = side, end = side, top = side, bottom = (item.width * Geometry.FRAME_BOTTOM).dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(Geometry.displayAspect(item.aspect))
                .background(Color(0xFF2A2724)),
        ) {
            if (picture != null) {
                AsyncImage(
                    model = picture,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(Modifier.matchParentSize().border(0.5.dp, Color.Black.copy(alpha = 0.18f)))
            if (item.type == ItemType.VIDEO) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size((item.width * 0.22f).dp)
                        .background(Color.Black.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "Video",
                        tint = Color.White,
                        modifier = Modifier.fillMaxSize(0.65f),
                    )
                }
            }
        }
    }
}

/** A link with its page's picture: the picture on top, then the title and the link itself. */
@Composable
private fun LinkCard(item: BoardItem, mediaDir: File, elevation: Dp) {
    val side = (item.width * Geometry.FRAME_SIDE).dp
    Column(
        Modifier
            .fillMaxWidth()
            .shadow(elevation, RoundedCornerShape(2.dp))
            .background(Brush.verticalGradient(listOf(PhotoPaper, Color(0xFFF1EDE4))))
            .padding(start = side, end = side, top = side, bottom = 10.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(Geometry.displayAspect(item.aspect))
                .background(Color(0xFF2A2724)),
        ) {
            AsyncImage(
                model = item.file?.let { File(mediaDir, it) },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.matchParentSize().border(0.5.dp, Color.Black.copy(alpha = 0.18f)))
        }
        Spacer(Modifier.height(6.dp))
        if (item.title.isNotBlank()) {
            Text(
                item.title,
                fontFamily = Handwriting,
                fontWeight = FontWeight.Bold,
                fontSize = 21.sp,
                lineHeight = 23.sp,
                color = Ink,
                maxLines = Geometry.CARD_TITLE_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.text.isNotBlank()) {
            Text(
                item.text,
                fontFamily = Handwriting,
                fontSize = 20.sp,
                lineHeight = 22.sp,
                color = Ink,
                maxLines = Geometry.CARD_TEXT_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
        item.url?.let { url ->
            Text(
                SharedText.host(url),
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = InkBlue,
                textDecoration = TextDecoration.Underline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StickyNote(item: BoardItem, elevation: Dp) {
    val paper = noteColor(item.color)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = (item.width * Geometry.NOTE_MIN_HEIGHT).dp)
            .shadow(elevation, RectangleShape)
            .background(Brush.verticalGradient(listOf(lerp(paper, Color.White, 0.25f), paper, lerp(paper, Color.Black, 0.05f))))
            .padding(start = 14.dp, end = 14.dp, top = 16.dp, bottom = 12.dp),
    ) {
        val heading = item.title.ifBlank { if (item.text.isBlank()) item.url?.let(SharedText::host).orEmpty() else "" }
        if (heading.isNotBlank()) {
            Text(
                heading,
                fontFamily = Handwriting,
                fontWeight = FontWeight.Bold,
                fontSize = 23.sp,
                lineHeight = 25.sp,
                color = Ink,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.text.isNotBlank()) {
            Text(
                item.text,
                fontFamily = Handwriting,
                fontSize = 21.sp,
                lineHeight = 23.sp,
                color = Ink,
                maxLines = Geometry.NOTE_MAX_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.url != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                item.url,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = InkBlue,
                textDecoration = TextDecoration.Underline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A round-headed pushpin, lit from the top left. */
@Composable
private fun BoxScope.Pin(color: Color, alpha: () -> Float) {
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .offset(y = (-7).dp)
            .size(17.dp)
            .graphicsLayer { this.alpha = alpha() }
            .drawBehind {
                val r = size.minDimension / 2
                drawCircle(Color.Black.copy(alpha = 0.28f), r, center + Offset(r * 0.35f, r * 0.55f))
                drawCircle(
                    Brush.radialGradient(
                        listOf(lerp(color, Color.White, 0.45f), color, lerp(color, Color.Black, 0.35f)),
                        center = center - Offset(r * 0.35f, r * 0.35f),
                        radius = r * 1.6f,
                    ),
                    r,
                )
                drawCircle(Color.White.copy(alpha = 0.65f), r * 0.2f, center - Offset(r * 0.38f, r * 0.38f))
            },
    )
}

/** A strip of masking tape across the top edge of a note. */
@Composable
private fun BoxScope.Tape() {
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .offset(y = (-9).dp)
            .rotate(-2.5f)
            .size(width = 62.dp, height = 19.dp)
            .background(Color(0xD9EFE6C8))
            .border(0.5.dp, Color(0x22000000)),
    )
}

/** Grab point on the bottom-right corner; stays finger-sized whatever the zoom. */
@Composable
private fun BoxScope.TurnHandle(cameraScale: () -> Float) {
    Box(
        Modifier
            .align(Alignment.BottomEnd)
            .offset(x = 15.dp, y = 15.dp)
            .size(30.dp)
            .graphicsLayer {
                val s = 1f / cameraScale()
                scaleX = s
                scaleY = s
            }
            .shadow(4.dp, CircleShape)
            .background(PinRed, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Refresh, contentDescription = "Resize and turn", tint = Color.White, modifier = Modifier.size(18.dp))
    }
}
