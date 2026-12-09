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

/** The three families of the web app: Inter (UI), Instrument Serif (headlines), JetBrains Mono (timecodes, tokens). */
@OptIn(ExperimentalTextApi::class)
object MixFonts {
    private fun inter(weight: Int) = Font(
        R.font.inter_variable,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.Setting("opsz", 14f)),
    )

    private fun mono(weight: Int) = Font(
        R.font.jetbrains_mono_variable,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
    )

    val Sans = FontFamily(inter(400), inter(500), inter(600), inter(700))
    val Serif = FontFamily(
        Font(R.font.instrument_serif_regular, FontWeight.Normal, FontStyle.Normal),
        Font(R.font.instrument_serif_italic, FontWeight.Normal, FontStyle.Italic),
    )
    val Mono = FontFamily(mono(400), mono(500))
}

/** Type scale mirroring the web: serif for titles, Inter for everything else, small caps-style eyebrows for sections. */
@Immutable
class MixTypography {
    /** h1: big serif page title. */
    val display = TextStyle(fontFamily = MixFonts.Serif, fontSize = 40.sp, lineHeight = 42.sp, letterSpacing = (-0.01).em)
    /** h3 / song and project names in headers. */
    val title = TextStyle(fontFamily = MixFonts.Serif, fontSize = 30.sp, lineHeight = 33.sp, letterSpacing = (-0.01).em)
    /** `.tile strong`, `.name strong`: names inside lists and tiles. */
    val name = TextStyle(fontFamily = MixFonts.Serif, fontSize = 23.sp, lineHeight = 26.sp, letterSpacing = (-0.01).em)
    val brand = TextStyle(fontFamily = MixFonts.Serif, fontSize = 26.sp, lineHeight = 28.sp, letterSpacing = (-0.01).em)
    val body = TextStyle(fontFamily = MixFonts.Sans, fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Normal)
    val bodyStrong = TextStyle(fontFamily = MixFonts.Sans, fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium)
    val label = TextStyle(fontFamily = MixFonts.Sans, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val button = TextStyle(fontFamily = MixFonts.Sans, fontSize = 15.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    val buttonSmall = TextStyle(fontFamily = MixFonts.Sans, fontSize = 13.sp, lineHeight = 13.sp, fontWeight = FontWeight.Medium)
    val meta = TextStyle(fontFamily = MixFonts.Sans, fontSize = 13.sp, lineHeight = 19.sp)
    val pill = TextStyle(fontFamily = MixFonts.Sans, fontSize = 12.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
    /** h2 / `.eyebrow`: uppercase, tracked-out section labels. Apply `.uppercase()` to the text. */
    val eyebrow = TextStyle(fontFamily = MixFonts.Sans, fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.12.em)
    val mono = TextStyle(fontFamily = MixFonts.Mono, fontSize = 13.sp, lineHeight = 18.sp)
    val tab = TextStyle(fontFamily = MixFonts.Sans, fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium)
}
