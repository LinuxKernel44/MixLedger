package io.github.linuxkernel44.mixledger.ui.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.linuxkernel44.mixledger.ui.theme.MixTheme

/** The app's one text primitive. Defaults to the body style in ink. */
@Composable
fun MxText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MixTheme.type.body,
    color: Color = MixTheme.colors.ink,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    textAlign: TextAlign? = null,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = if (textAlign != null) style.copy(color = color, textAlign = textAlign) else style.copy(color = color),
        maxLines = maxLines,
        overflow = overflow,
    )
}

/** Small uppercase section label (the web's `h2` / `.eyebrow`). */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = MixTheme.colors.muted) {
    MxText(text.uppercase(), modifier, MixTheme.type.eyebrow, color)
}
