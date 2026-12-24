@file:OptIn(ExperimentalTextApi::class)

package com.myrgic.stage.ui

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.myrgic.stage.R

/** Tokens from myrgic/design, `design-systems/myrgic/colors_and_type.css`. Same names, same values. */
object Tokens {
    val bg = Color(0xFF050505)
    val bgCard = Color(0xFF0C0C0D)
    val bgElevated = Color(0xFF131315)
    val border = Color(0xFF26262A)
    val borderLight = Color(0xFF3A3A3F)
    val fg = Color(0xFFFAFAFA)
    val fg2 = Color(0xFFD5D5D6)
    val fg3 = Color(0xFFA0A0A4)
    val fg4 = Color(0xFF707073)
    val accent = Color(0xFFB794FF)
}

private fun fraunces(weight: FontWeight, opsz: Float, soft: Float) = FontFamily(
    Font(
        R.font.fraunces, weight,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(weight.weight), FontVariation.Setting("opsz", opsz), FontVariation.Setting("SOFT", soft),
        ),
    ),
)

private val mono = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium).map {
        Font(R.font.jetbrains_mono, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

object Type {
    val wordmark = TextStyle(
        fontFamily = fraunces(FontWeight.Normal, 144f, 50f), fontWeight = FontWeight.Normal,
        fontSize = 56.sp, lineHeight = 60.sp, letterSpacing = (-0.02).em, color = Tokens.fg,
    )
    val h2 = TextStyle(
        fontFamily = fraunces(FontWeight.Medium, 32f, 0f), fontWeight = FontWeight.Medium,
        fontSize = 32.sp, lineHeight = 37.sp, letterSpacing = (-0.025).em, color = Tokens.fg,
    )
    val h3 = TextStyle(
        fontFamily = fraunces(FontWeight.Normal, 22f, 0f), fontWeight = FontWeight.Normal,
        fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.01).em, color = Tokens.fg,
    )
    val body = TextStyle(fontFamily = mono, fontSize = 14.sp, lineHeight = 22.sp, color = Tokens.fg2)
    val small = TextStyle(fontFamily = mono, fontSize = 12.sp, lineHeight = 18.sp, color = Tokens.fg3)

    /** The structural label. Set its text in capitals. */
    val code = TextStyle(fontFamily = mono, fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = 0.2.em, color = Tokens.fg)
    val eyebrow = TextStyle(fontFamily = mono, fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.18.em, color = Tokens.fg3)
}

@Composable
fun StageTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Tokens.accent, onPrimary = Tokens.bg,
        background = Tokens.bg, onBackground = Tokens.fg2,
        surface = Tokens.bg, onSurface = Tokens.fg2, onSurfaceVariant = Tokens.fg3,
        surfaceContainer = Tokens.bgElevated, surfaceContainerHigh = Tokens.bgElevated,
        outline = Tokens.border, outlineVariant = Tokens.border,
    )
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(
            LocalTextSelectionColors provides TextSelectionColors(Tokens.accent, Tokens.accent.copy(alpha = 0.3f)),
            content = content,
        )
    }
}
