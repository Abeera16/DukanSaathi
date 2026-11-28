package com.dukansaathi.app.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.dukansaathi.app.R

/** Approved palette: maroon, warm white and gold (tokens.json of the design system). */
object DsColors {
    val Bg = Color(0xFFF7F3F0)
    val Surface = Color(0xFFFFFFFF)
    val Surface2 = Color(0xFFFAF7F5)
    val Surface3 = Color(0xFFEFE8E4)
    val Ink = Color(0xFF231A1C)
    val Ink2 = Color(0xFF615558)
    val Ink3 = Color(0xFF958A8C)
    val Line = Color(0xFFEBE3DF)
    val LineStrong = Color(0xFFD2C6C1)
    val Primary = Color(0xFF6B1E2E)
    val PrimaryPress = Color(0xFF521623)
    val PrimarySoft = Color(0xFFF3E3E6)
    val OnHero2 = Color(0xFFEBCDD3)
    val HeroDivider = Color(0x29FFFFFF)
    val Gold = Color(0xFFC9A24A)
    val GoldOnMaroon = Color(0xFFF3DDA6)
    val Warn = Color(0xFFC27C0E)
    val WarnSoft = Color(0xFFF8EBD3)
    val WarnInk = Color(0xFF7D4F06)
    val Crit = Color(0xFFD23B2F)
    val CritSoft = Color(0xFFFCE4E1)
    val CritInk = Color(0xFFA3261C)
    val CritOnMaroon = Color(0xFFF6CFCB)
    val Offline = Color(0xFF2A2E34)
    val Scrim = Color(0x73231A1C)
}

val Fraunces = FontFamily(Font(R.font.fraunces_semibold, FontWeight.SemiBold))
val SourceSans = FontFamily(
    Font(R.font.source_sans_3_regular, FontWeight.Normal),
    Font(R.font.source_sans_3_medium, FontWeight.Medium),
    Font(R.font.source_sans_3_semibold, FontWeight.SemiBold),
)
val Nastaliq = FontFamily(
    Font(R.font.noto_nastaliq_urdu_regular, FontWeight.Normal),
    Font(R.font.noto_nastaliq_urdu_semibold, FontWeight.SemiBold),
)

/** Text styles from the mockups. In Urdu mode body text switches to Nastaliq with taller lines. */
class DsType(val urdu: Boolean) {
    private val body = if (urdu) Nastaliq else SourceSans
    private val display = if (urdu) Nastaliq else Fraunces
    private fun lh(sp: Float) = if (urdu) (sp * 2.2f).sp else (sp * 1.42f).sp

    val appBar = TextStyle(fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = if (urdu) 40.sp else 26.sp)
    val h1 = TextStyle(fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = if (urdu) 46.sp else 28.sp)
    val h2 = TextStyle(fontFamily = display, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = if (urdu) 38.sp else 24.sp)
    val h3 = TextStyle(fontFamily = body, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = lh(15f))
    val body1 = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = lh(15f))
    val sm = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = lh(13f))
    val xs = TextStyle(fontFamily = body, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = lh(12f))
    val label = TextStyle(fontFamily = body, fontWeight = FontWeight.Medium, fontSize = 12.5.sp, lineHeight = lh(12f), color = DsColors.Ink2)
    val overline = TextStyle(fontFamily = SourceSans, fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp, lineHeight = 16.sp, letterSpacing = 0.04.em, color = DsColors.Ink2)
    val button = TextStyle(fontFamily = body, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = if (urdu) 30.sp else 20.sp)
    // Amounts always use Fraunces with lining figures (numbers read the same in both languages).
    val big = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp, fontFeatureSettings = "'lnum', 'tnum'")
    val heroBig = big.copy(fontSize = 25.sp, lineHeight = 30.sp)
    val huge = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 40.sp, fontFeatureSettings = "'lnum', 'tnum'")
    val num = TextStyle(fontFamily = SourceSans, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 21.sp, fontFeatureSettings = "'tnum'")
    /** Urdu content (transcripts, messages) is always Nastaliq, RTL. */
    val urduText = TextStyle(fontFamily = Nastaliq, fontSize = 15.sp, lineHeight = 2.45.em)
    val urduLarge = TextStyle(fontFamily = Nastaliq, fontSize = 17.sp, lineHeight = 2.4.em)
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp, color = DsColors.Ink2)
}

val LocalDsType = staticCompositionLocalOf { DsType(false) }

object Ds {
    val type: DsType @Composable get() = LocalDsType.current
}

@Composable
fun DukanSaathiTheme(urdu: Boolean = false, content: @Composable () -> Unit) {
    val scheme = lightColorScheme(
        primary = DsColors.Primary,
        onPrimary = Color.White,
        primaryContainer = DsColors.PrimarySoft,
        onPrimaryContainer = DsColors.Primary,
        secondary = DsColors.Gold,
        background = DsColors.Bg,
        onBackground = DsColors.Ink,
        surface = DsColors.Surface,
        onSurface = DsColors.Ink,
        surfaceVariant = DsColors.Surface3,
        onSurfaceVariant = DsColors.Ink2,
        outline = DsColors.LineStrong,
        outlineVariant = DsColors.Line,
        error = DsColors.Crit,
        errorContainer = DsColors.CritSoft,
        onErrorContainer = DsColors.CritInk,
        surfaceContainerHigh = DsColors.Surface,
        surfaceContainer = DsColors.Surface,
        surfaceContainerLow = DsColors.Surface2,
        scrim = DsColors.Scrim,
    )
    val type = DsType(urdu)
    CompositionLocalProvider(LocalDsType provides type) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
