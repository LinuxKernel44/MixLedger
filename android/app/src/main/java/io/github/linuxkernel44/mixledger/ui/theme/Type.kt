package io.github.linuxkernel44.mixledger.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.linuxkernel44.mixledger.R

/** Figtree (a rounded humanist sans) for everything, JetBrains Mono for timecodes and tokens. */
@OptIn(ExperimentalTextApi::class)
object MixFonts {
    private fun figtree(weight: Int, style: FontStyle) = Font(
        if (style == FontStyle.Italic) R.font.figtree_italic_variable else R.font.figtree_variable,
        weight = FontWeight(weight),
        style = style,
        variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
    )

    private fun mono(weight: Int) = Font(
        R.font.jetbrains_mono_variable,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
    )

    private val weights = listOf(400, 500, 600, 700, 800)
    val Sans = FontFamily(weights.flatMap { listOf(figtree(it, FontStyle.Normal), figtree(it, FontStyle.Italic)) })
    val Mono = FontFamily(mono(400), mono(500))
}

/** Type scale: heavy Figtree for titles, regular for text, small tracked-out eyebrows for sections. */
@Immutable
class MixTypography {
    /** Big page title. */
    val display = TextStyle(fontFamily = MixFonts.Sans, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.015).em)
    /** Song and project names in headers. */
    val title = TextStyle(fontFamily = MixFonts.Sans, fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.01).em)
    /** Names inside lists and tiles. */
    val name = TextStyle(fontFamily = MixFonts.Sans, fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.01).em)
    val brand = TextStyle(fontFamily = MixFonts.Sans, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.015).em)
    val body = TextStyle(fontFamily = MixFonts.Sans, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal)
    val bodyStrong = TextStyle(fontFamily = MixFonts.Sans, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
    val label = TextStyle(fontFamily = MixFonts.Sans, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val button = TextStyle(fontFamily = MixFonts.Sans, fontSize = 15.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold)
    val buttonSmall = TextStyle(fontFamily = MixFonts.Sans, fontSize = 13.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold)
    val meta = TextStyle(fontFamily = MixFonts.Sans, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
    val pill = TextStyle(fontFamily = MixFonts.Sans, fontSize = 12.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
    /** Uppercase, tracked-out section labels. Apply `.uppercase()` to the text. */
    val eyebrow = TextStyle(fontFamily = MixFonts.Sans, fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.12.em)
    val mono = TextStyle(fontFamily = MixFonts.Mono, fontSize = 13.sp, lineHeight = 18.sp)
    val tab = TextStyle(fontFamily = MixFonts.Sans, fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold)
}
