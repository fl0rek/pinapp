package io.github.fl0rek.pinapp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import io.github.fl0rek.pinapp.R

val Paper = Color(0xFFF6F0E4)
val PaperShade = Color(0xFFE9DFCC)
val Card = Color(0xFFFCF9F2)
val PhotoPaper = Color(0xFFFBF9F4)
val Ink = Color(0xFF2E2A25)
val InkSoft = Color(0xFF6F665B)
val InkBlue = Color(0xFF2B4F8C)
val PinRed = Color(0xFFC8442F)
val Cork = Color(0xFFC49A6C)

/** Sticky-note papers; a note stores an index into this list. */
val NoteColors = listOf(
    Color(0xFFFFF1A8), // yellow
    Color(0xFFFFCFDA), // pink
    Color(0xFFC6E6F5), // blue
    Color(0xFFD2ECC4), // green
    Color(0xFFFBF7EC), // index card
)

fun noteColor(index: Int) = NoteColors[index.mod(NoteColors.size)]

val PinColors = listOf(PinRed, Color(0xFF2F6FB0), Color(0xFF3B8F5A), Color(0xFFE0A526), Color(0xFF7A4FA3))

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Handwriting = FontFamily(
    Font(R.font.caveat, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.caveat, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

private val Colors = lightColorScheme(
    primary = PinRed,
    onPrimary = Color.White,
    secondary = InkBlue,
    background = Paper,
    onBackground = Ink,
    surface = Paper,
    onSurface = Ink,
    surfaceVariant = PaperShade,
    onSurfaceVariant = InkSoft,
    surfaceContainer = Card,
    surfaceContainerHigh = Card,
    surfaceContainerHighest = PaperShade,
    surfaceContainerLow = Card,
    outline = Color(0xFFB8AB97),
    outlineVariant = Color(0xFFD9CDB9),
)

@Composable
fun PinTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}
