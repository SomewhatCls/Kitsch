package com.example.kitsch.core.designsystem

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import com.example.kitsch.domain.model.GamePageTheme

@Composable
fun KitschTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> KitschDarkColorScheme
        else -> KitschLightColorScheme
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        content = content
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun animateColorSchemeAsState(target: ColorScheme): ColorScheme {
    val spec = MaterialTheme.motionScheme.defaultEffectsSpec<Color>()

    val primary by animateColorAsState(target.primary, spec, label = "primary")
    val onPrimary by animateColorAsState(target.onPrimary, spec, label = "onPrimary")
    val primaryContainer by animateColorAsState(target.primaryContainer, spec, label = "primaryContainer")
    val onPrimaryContainer by animateColorAsState(target.onPrimaryContainer, spec, label = "onPrimaryContainer")
    val secondary by animateColorAsState(target.secondary, spec, label = "secondary")
    val onSecondary by animateColorAsState(target.onSecondary, spec, label = "onSecondary")
    val secondaryContainer by animateColorAsState(target.secondaryContainer, spec, label = "secondaryContainer")
    val onSecondaryContainer by animateColorAsState(target.onSecondaryContainer, spec, label = "onSecondaryContainer")
    val tertiary by animateColorAsState(target.tertiary, spec, label = "tertiary")
    val onTertiary by animateColorAsState(target.onTertiary, spec, label = "onTertiary")
    val tertiaryContainer by animateColorAsState(target.tertiaryContainer, spec, label = "tertiaryContainer")
    val onTertiaryContainer by animateColorAsState(target.onTertiaryContainer, spec, label = "onTertiaryContainer")
    val background by animateColorAsState(target.background, spec, label = "background")
    val onBackground by animateColorAsState(target.onBackground, spec, label = "onBackground")
    val surface by animateColorAsState(target.surface, spec, label = "surface")
    val onSurface by animateColorAsState(target.onSurface, spec, label = "onSurface")
    val surfaceVariant by animateColorAsState(target.surfaceVariant, spec, label = "surfaceVariant")
    val onSurfaceVariant by animateColorAsState(target.onSurfaceVariant, spec, label = "onSurfaceVariant")
    val surfaceContainerLowest by animateColorAsState(target.surfaceContainerLowest, spec, label = "surfaceContainerLowest")
    val surfaceContainerLow by animateColorAsState(target.surfaceContainerLow, spec, label = "surfaceContainerLow")
    val surfaceContainer by animateColorAsState(target.surfaceContainer, spec, label = "surfaceContainer")
    val surfaceContainerHigh by animateColorAsState(target.surfaceContainerHigh, spec, label = "surfaceContainerHigh")
    val surfaceContainerHighest by animateColorAsState(target.surfaceContainerHighest, spec, label = "surfaceContainerHighest")
    val outline by animateColorAsState(target.outline, spec, label = "outline")
    val outlineVariant by animateColorAsState(target.outlineVariant, spec, label = "outlineVariant")

    return target.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        background = background,
        onBackground = onBackground,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainerLowest = surfaceContainerLowest,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        outline = outline,
        outlineVariant = outlineVariant
    )
}

/**
 * Derives an adaptive, WCAG-contrast-guaranteed Material 3 ColorScheme from an itch.io game page's
 * custom theme colors (background, body surface, text, and link/button accent).
 */
fun ColorScheme.withGamePageTheme(theme: GamePageTheme?): ColorScheme {
    if (theme == null) return this
    val rawSurface = parseHexColor(theme.surfaceColorHex) ?: parseHexColor(theme.backgroundColorHex)
    val rawBg = parseHexColor(theme.backgroundColorHex) ?: rawSurface
    val rawText = parseHexColor(theme.textColorHex)
    val rawAccent = parseHexColor(theme.accentColorHex)

    if (rawSurface == null && rawBg == null && rawAccent == null) return this

    val isDarkTheme = this.surface.luminance() < 0.5f
    val surface = tameSurfaceColor(rawSurface ?: this.surface, isDarkTheme = isDarkTheme)
    val background = tameSurfaceColor(rawBg ?: rawSurface ?: this.surface, isDarkTheme = isDarkTheme)
    val baseInk = bestOnColor(surface)
    val usesLightInk = baseInk == Color(0xFFFFFFFF)

    // Step containers in the direction that INCREASES contrast with baseInk, so onSurface
    // remains highly readable across surface, cards, floating toolbar, and navigation bar.
    val containerStepTarget = if (usesLightInk) {
        Color.White
    } else {
        Color.Black
    }
    val surfaceContainerLow = lerp(surface, containerStepTarget, if (usesLightInk) 0.05f else 0.03f)
    val surfaceContainer = lerp(surface, containerStepTarget, if (usesLightInk) 0.09f else 0.06f)
    val surfaceContainerHigh = lerp(surface, containerStepTarget, if (usesLightInk) 0.14f else 0.10f)
    val surfaceContainerHighest = lerp(surface, containerStepTarget, if (usesLightInk) 0.19f else 0.14f)

    // Strict WCAG AA/AAA text contrast on surface AND container levels
    val safeOnSurface = ensureContrastAgainstAll(
        candidate = rawText ?: baseInk,
        backgrounds = listOf(surface, surfaceContainer, surfaceContainerHighest),
        minRatio = 5.0f
    )
    val safeOnSurfaceVariant = ensureContrastAgainstAll(
        candidate = lerp(safeOnSurface, surface, 0.18f),
        backgrounds = listOf(surface, surfaceContainer),
        minRatio = 4.5f
    )

    // Harmonize primary accent and guarantee BOTH button-vs-container and text-vs-button contrast
    val seedAccent = tameAccentColor(
        rawAccent ?: rawSurface ?: lerp(surface, if (usesLightInk) Color.White else Color.Black, 0.55f)
    )
    val primary = ensureContrastingButtonColor(seedAccent, againstSurface = surfaceContainerHighest)
    val onPrimary = ensureContrast(bestOnColor(primary), primary, minRatio = 4.8f)

    val primaryContainer = ensureContrastingButtonColor(
        seed = lerp(primary, surfaceContainerHigh, 0.35f),
        againstSurface = surface
    )
    val onPrimaryContainer = ensureContrast(bestOnColor(primaryContainer), primaryContainer, minRatio = 4.8f)

    // Secondary & nav-bar active indicator pill harmonized with the game palette (no leftover app blue/purple!)
    val secondary = ensureContrast(
        candidate = lerp(primary, safeOnSurface, 0.35f),
        background = surfaceContainer,
        minRatio = 4.5f
    )
    val onSecondary = ensureContrast(bestOnColor(secondary), secondary, minRatio = 4.8f)
    val secondaryContainer = ensureContrastingButtonColor(
        seed = lerp(primary, surfaceContainerHighest, 0.30f),
        againstSurface = surfaceContainer
    )
    val onSecondaryContainer = ensureContrast(bestOnColor(secondaryContainer), secondaryContainer, minRatio = 4.8f)

    // Tertiary (rating badge, highlights) harmonized with game surface so it never clashes
    val tertiaryContainer = ensureContrastingButtonColor(
        seed = lerp(safeOnSurface, surface, 0.12f),
        againstSurface = surface
    )
    val onTertiaryContainer = ensureContrast(bestOnColor(tertiaryContainer), tertiaryContainer, minRatio = 4.8f)
    val tertiary = primary
    val onTertiary = onPrimary

    val outline = ensureContrast(lerp(safeOnSurface, surface, 0.45f), surface, minRatio = 3.0f)
    val outlineVariant = ensureContrast(lerp(safeOnSurface, surface, 0.60f), surface, minRatio = 2.2f)

    return copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = tertiary,
        onTertiary = onTertiary,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = onTertiaryContainer,
        background = background,
        onBackground = safeOnSurface,
        surface = surface,
        onSurface = safeOnSurface,
        surfaceVariant = surfaceContainerHigh,
        onSurfaceVariant = safeOnSurfaceVariant,
        surfaceContainerLowest = background,
        surfaceContainerLow = surfaceContainerLow,
        surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainerHigh,
        surfaceContainerHighest = surfaceContainerHighest,
        outline = outline,
        outlineVariant = outlineVariant
    )
}

internal fun parseHexColor(hex: String?): Color? {
    val clean = hex?.trim()?.removePrefix("#") ?: return null
    val normalized = when (clean.length) {
        3 -> "${clean[0]}${clean[0]}${clean[1]}${clean[1]}${clean[2]}${clean[2]}"
        6 -> clean
        8 -> clean.substring(0, 6)
        else -> return null
    }
    val rgb = normalized.toLongOrNull(16) ?: return null
    return Color((0xFF000000L or rgb).toInt())
}

internal fun contrastRatio(c1: Color, c2: Color): Float {
    val l1 = maxOf(c1.luminance(), c2.luminance())
    val l2 = minOf(c1.luminance(), c2.luminance())
    return (l1 + 0.05f) / (l2 + 0.05f)
}

internal fun bestOnColor(background: Color): Color {
    val darkInk = Color(0xFF141010)
    val lightInk = Color(0xFFFFFFFF)
    return if (contrastRatio(lightInk, background) >= contrastRatio(darkInk, background)) {
        lightInk
    } else {
        darkInk
    }
}

private fun ensureContrast(candidate: Color, background: Color, minRatio: Float): Color {
    if (contrastRatio(candidate, background) >= minRatio) return candidate
    val target = bestOnColor(background)
    var step = 0.1f
    while (step <= 1.0f) {
        val mixed = lerp(candidate, target, step)
        if (contrastRatio(mixed, background) >= minRatio) return mixed
        step += 0.1f
    }
    return target
}

private fun ensureContrastAgainstAll(
    candidate: Color,
    backgrounds: List<Color>,
    minRatio: Float
): Color {
    if (backgrounds.all { contrastRatio(candidate, it) >= minRatio }) return candidate
    val primaryBg = backgrounds.first()
    val target = bestOnColor(primaryBg)
    var step = 0.1f
    while (step <= 1.0f) {
        val mixed = lerp(candidate, target, step)
        if (backgrounds.all { contrastRatio(mixed, it) >= minRatio }) return mixed
        step += 0.1f
    }
    return target
}

/**
 * Ensures a filled button/pill color stands out from its surrounding surface AND
 * supports >= 4.8:1 text contrast with either white or near-black ink.
 */
private fun ensureContrastingButtonColor(seed: Color, againstSurface: Color): Color {
    if (contrastRatio(seed, againstSurface) >= 2.2f &&
        contrastRatio(bestOnColor(seed), seed) >= 4.8f
    ) {
        return seed
    }
    val target = bestOnColor(againstSurface)
    var step = 0.15f
    while (step <= 1.0f) {
        val candidate = lerp(seed, target, step)
        if (contrastRatio(candidate, againstSurface) >= 2.2f &&
            contrastRatio(bestOnColor(candidate), candidate) >= 4.8f
        ) {
            return candidate
        }
        step += 0.1f
    }
    return target
}

/**
 * Dampens hypersaturated / neon game page backgrounds into comfortable Material 3 tonal surfaces
 * while preserving the page's hue identity. When [isDarkTheme] is provided, lightness is also
 * adapted to fit the active light or dark app theme (preventing bright pages in dark mode and
 * pitch-black pages in light mode).
 */
internal fun tameSurfaceColor(color: Color, isDarkTheme: Boolean? = null): Color {
    val (h, s, l) = rgbToHsl(color)

    // Soft-compress saturation above 0.25 so muted/earthy tones stay faithful
    // while neon colors (S -> 1.0) cap cleanly at ~0.34.
    val tamedS = if (s <= 0.25f) {
        s
    } else {
        (0.25f + (s - 0.25f) * 0.12f).coerceAtMost(0.34f)
    }

    val tamedL = when (isDarkTheme) {
        true -> {
            // Keep dark surfaces dark and remap bright/mid-tone pages into a moody tinted dark band.
            if (l <= 0.20f) {
                l.coerceAtLeast(0.08f)
            } else {
                // Compress l in (0.20..1.0) into (0.20..0.13) so bright pages never glare in dark mode
                val t = ((l - 0.20f) / 0.80f).coerceIn(0f, 1f)
                (0.20f - t * 0.07f).coerceIn(0.11f, 0.20f)
            }
        }
        false -> {
            // Keep light surfaces comfortably light and lift dark pages into a soft pastel tint.
            if (l >= 0.82f) {
                l.coerceAtMost(0.96f)
            } else {
                val t = (l / 0.82f).coerceIn(0f, 1f)
                (0.84f + t * 0.09f).coerceIn(0.84f, 0.94f)
            }
        }
        null -> {
            if (s <= 0.25f) return color
            if (s > 0.45f && l in 0.26f..0.82f) {
                val excess = ((s - 0.45f) / 0.55f).coerceIn(0f, 1f)
                val targetL = if (color.luminance() >= 0.22f) 0.89f else 0.18f
                l + (targetL - l) * (excess * 0.82f)
            } else {
                l
            }
        }
    }

    val finalS = when (isDarkTheme) {
        true -> tamedS.coerceAtMost(0.32f)
        false -> tamedS.coerceAtMost(0.30f)
        null -> tamedS
    }

    return hslToColor(h, finalS, tamedL)
}

/**
 * Keeps accent colors expressive for buttons and highlights while preventing raw neon glare.
 */
internal fun tameAccentColor(color: Color): Color {
    val (h, s, l) = rgbToHsl(color)
    if (s <= 0.52f) return color
    val tamedS = (0.52f + (s - 0.52f) * 0.30f).coerceAtMost(0.66f)
    return hslToColor(h, tamedS, l)
}

internal fun rgbToHsl(color: Color): Triple<Float, Float, Float> {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val delta = max - min
    val l = (max + min) / 2f

    if (delta == 0f) return Triple(0f, 0f, l)

    val s = if (l < 0.5f) delta / (max + min) else delta / (2f - max - min)
    val h = when (max) {
        r -> ((g - b) / delta + if (g < b) 6f else 0f)
        g -> ((b - r) / delta + 2f)
        else -> ((r - g) / delta + 4f)
    } * 60f

    return Triple((h % 360f + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

internal fun hslToColor(h: Float, s: Float, l: Float): Color {
    if (s == 0f) return Color(l, l, l, 1f)
    val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
    val p = 2f * l - q
    val hk = ((h % 360f) + 360f) % 360f / 360f

    fun hueToRgb(tRaw: Float): Float {
        val t = when {
            tRaw < 0f -> tRaw + 1f
            tRaw > 1f -> tRaw - 1f
            else -> tRaw
        }
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 0.5f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }.coerceIn(0f, 1f)
    }

    return Color(
        red = hueToRgb(hk + 1f / 3f),
        green = hueToRgb(hk),
        blue = hueToRgb(hk - 1f / 3f),
        alpha = 1f
    )
}
