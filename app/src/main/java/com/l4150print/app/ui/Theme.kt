/*
 * L4150 Print
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version. See the LICENSE file.
 */
package com.l4150print.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.l4150print.app.Appearance
import com.l4150print.app.R

private val Light = lightColorScheme(
    primary = Color(0xFF1D5ED4),
    background = Color(0xFFF4F5F9),
    onBackground = Color(0xFF1B2232),
    surface = Color.White,
    onSurface = Color(0xFF1B2232),
    onSurfaceVariant = Color(0xFF5B6477),
    outline = Color(0xFFD5DAE4),
    secondaryContainer = Color(0xFFE5EDFA),
    onSecondaryContainer = Color(0xFF1A4FB0),
    surfaceContainerHigh = Color.White, // dialogs
    surfaceContainer = Color.White, // menus
    errorContainer = Color(0xFFFDEBE9),
    onErrorContainer = Color(0xFF1B2232),
    error = Color(0xFFAE291F),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8CB3FE),
    onPrimary = Color(0xFF10141D),
    background = Color(0xFF10141D),
    onBackground = Color(0xFFF1F3F8),
    surface = Color(0xFF191F2B),
    onSurface = Color(0xFFF1F3F8),
    onSurfaceVariant = Color(0xFFA3ACBD),
    outline = Color(0xFF343C4C),
    secondaryContainer = Color(0xFF1C2C4E),
    onSecondaryContainer = Color(0xFFBCD2FF),
    surfaceContainerHigh = Color(0xFF191F2B),
    surfaceContainer = Color(0xFF232A3A),
    errorContainer = Color(0xFF391A18),
    onErrorContainer = Color(0xFFF1F3F8),
    error = Color(0xFFFCB4AD),
)

/** The design's colours that Material has no place for. */
class ExtraColours(
    val ready: Color,
    val onReady: Color,
    val busy: Color,
    val busyTitle: Color,
    val errorTitle: Color,
    val hint: Color,
    val track: Color,
    val railTrack: Color,
)

private val LightExtra = ExtraColours(
    ready = Color(0xFFDDF4E4),
    onReady = Color(0xFF19653F),
    busy = Color(0xFFFDF2D4),
    busyTitle = Color(0xFF694B02),
    errorTitle = Color(0xFF8C1F15),
    hint = Color(0xFFEEF1F8),
    track = Color(0xFFE1E6EF),
    railTrack = Color(0xFFDAE5F9),
)

private val DarkExtra = ExtraColours(
    ready = Color(0xFF14361E),
    onReady = Color(0xFF91DDAA),
    busy = Color(0xFF34290B),
    busyTitle = Color(0xFFF4CD6E),
    errorTitle = Color(0xFFFCB4AD),
    hint = Color(0xFF232A3A),
    track = Color(0xFF2B3346),
    railTrack = Color(0xFF212F4A),
)

private val LocalExtra = staticCompositionLocalOf { LightExtra }
val MaterialTheme.extra: ExtraColours @Composable get() = LocalExtra.current

@OptIn(ExperimentalTextApi::class)
private val Figtree = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
        Font(R.font.figtree, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

private val Type = Typography().run {
    fun TextStyle.figtree() = copy(fontFamily = Figtree)
    Typography(
        displayLarge.figtree(), displayMedium.figtree(), displaySmall.figtree(),
        headlineLarge.figtree(), headlineMedium.figtree(), headlineSmall.figtree(),
        titleLarge.figtree(), titleMedium.figtree(), titleSmall.figtree(),
        bodyLarge.figtree(), bodyMedium.figtree(), bodySmall.figtree(),
        labelLarge.figtree(), labelMedium.figtree(), labelSmall.figtree(),
    )
}

@Composable
fun Appearance.isDark(): Boolean = when (this) {
    Appearance.SYSTEM -> isSystemInDarkTheme()
    Appearance.LIGHT -> false
    Appearance.DARK -> true
}

@Composable
fun AppTheme(dark: Boolean, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalExtra provides if (dark) DarkExtra else LightExtra) {
        MaterialTheme(if (dark) Dark else Light, typography = Type, content = content)
    }
