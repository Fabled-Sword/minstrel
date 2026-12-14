package com.fabledsword.minstrel.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.fabledsword.minstrel.R

/**
 * Bundled typefaces, vendored into res/font by tools/vendor-fonts.py.
 *
 * Bundled rather than fetched through the Play Services font provider:
 * that is a network dependency for rendering, which a deployed instance is
 * not guaranteed, and the provider is absent entirely on devices without
 * Play Services, where text silently falls back to the platform default.
 * Bundling costs ~0.86 MB of APK and removes both failure modes.
 *
 * Per FabledSword design system:
 *   - Fraunces — display + headline (mythic serif)
 *   - Inter — body + label (clean sans for UI text)
 *   - JetBrains Mono — technical / monospace
 * Weights are restricted to 400 (regular) and 500 (medium) only.
 *
 * Each res/font entry is a single static instance, not a variable font: the
 * weight declared beside it here must match the file's own OS/2
 * usWeightClass, which the vendoring script asserts on download.
 */
private val Fraunces =
    FontFamily(
        Font(R.font.fraunces_regular, FontWeight.W400, FontStyle.Normal),
        Font(R.font.fraunces_medium, FontWeight.W500, FontStyle.Normal),
    )

private val Inter =
    FontFamily(
        Font(R.font.inter_regular, FontWeight.W400, FontStyle.Normal),
        Font(R.font.inter_medium, FontWeight.W500, FontStyle.Normal),
    )

private val JetBrainsMono =
    FontFamily(
        Font(R.font.jetbrains_mono_regular, FontWeight.W400, FontStyle.Normal),
    )

/**
 * FabledSword Material 3 Typography mapping. Display/headline slots use
 * Fraunces; title/body/label use Inter; the smallest label slots step down
 * to JetBrains Mono for technical/code surfaces. Sizes follow Material 3
 * defaults; the project's "Fraunces ≥18px" rule is satisfied because every
 * Fraunces-bearing slot is 18sp or larger.
 */
val MinstrelTypography =
    Typography(
        displayLarge = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.W500, fontSize = 32.sp),
        displayMedium = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.W500, fontSize = 28.sp),
        displaySmall = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.W500, fontSize = 24.sp),
        headlineLarge = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.W500, fontSize = 22.sp),
        headlineMedium = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.W500, fontSize = 20.sp),
        headlineSmall = TextStyle(fontFamily = Fraunces, fontWeight = FontWeight.W500, fontSize = 18.sp),
        titleLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.W500, fontSize = 18.sp),
        titleMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.W500, fontSize = 16.sp),
        titleSmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.W500, fontSize = 14.sp),
        bodyLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.W400, fontSize = 16.sp),
        bodyMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.W400, fontSize = 14.sp),
        bodySmall = TextStyle(fontFamily = Inter, fontWeight = FontWeight.W400, fontSize = 12.sp),
        labelLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.W500, fontSize = 14.sp),
        labelMedium = TextStyle(fontFamily = JetBrainsMono, fontWeight = FontWeight.W400, fontSize = 12.sp),
        labelSmall = TextStyle(fontFamily = JetBrainsMono, fontWeight = FontWeight.W400, fontSize = 11.sp),
    )
