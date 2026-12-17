package de.nextinternet.kitsch.core.designsystem

import de.nextinternet.kitsch.domain.model.GamePageTheme
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {

    @Test
    fun `withGamePageTheme guarantees readable WCAG contrast on mid-tone, dark, bright, and pastel themes`() {
        val trickyThemes = listOf(
            // CafeDrop mid-tone brown with low-contrast tan accent
            GamePageTheme(
                backgroundColorHex = "#9E684E",
                surfaceColorHex = "#9E684E",
                textColorHex = "#E8D5C8",
                accentColorHex = "#C48A72"
            ),
            // Pure black with dark red accent
            GamePageTheme(
                backgroundColorHex = "#000000",
                surfaceColorHex = "#0A0A0A",
                textColorHex = "#444444",
                accentColorHex = "#550011"
            ),
            // Bright neon yellow
            GamePageTheme(
                backgroundColorHex = "#FFE600",
                surfaceColorHex = "#FFF04D",
                textColorHex = "#FFFFAA",
                accentColorHex = "#FFCC00"
            ),
            // Pure white with light grey text
            GamePageTheme(
                backgroundColorHex = "#FFFFFF",
                surfaceColorHex = "#FFFFFF",
                textColorHex = "#CCCCCC",
                accentColorHex = "#EEEEEE"
            )
        )

        trickyThemes.forEach { theme ->
            val scheme = KitschLightColorScheme.withGamePageTheme(theme)

            assertTrue(
                "onSurface contrast failed for $theme: ${contrastRatio(scheme.onSurface, scheme.surface)}",
                contrastRatio(scheme.onSurface, scheme.surface) >= 4.5f
            )
            assertTrue(
                "onSurface contrast on nav bar failed for $theme: ${contrastRatio(scheme.onSurface, scheme.surfaceContainer)}",
                contrastRatio(scheme.onSurface, scheme.surfaceContainer) >= 4.5f
            )
            assertTrue(
                "onSurface contrast on floating toolbar failed for $theme: ${contrastRatio(scheme.onSurface, scheme.surfaceContainerHighest)}",
                contrastRatio(scheme.onSurface, scheme.surfaceContainerHighest) >= 4.5f
            )
            assertTrue(
                "onSurfaceVariant contrast on nav bar failed for $theme: ${contrastRatio(scheme.onSurfaceVariant, scheme.surfaceContainer)}",
                contrastRatio(scheme.onSurfaceVariant, scheme.surfaceContainer) >= 4.5f
            )
            assertTrue(
                "onPrimary contrast failed for $theme: ${contrastRatio(scheme.onPrimary, scheme.primary)}",
                contrastRatio(scheme.onPrimary, scheme.primary) >= 4.5f
            )
            assertTrue(
                "onPrimaryContainer contrast failed for $theme: ${contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer)}",
                contrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5f
            )
            assertTrue(
                "onSecondaryContainer contrast failed for $theme: ${contrastRatio(scheme.onSecondaryContainer, scheme.secondaryContainer)}",
                contrastRatio(scheme.onSecondaryContainer, scheme.secondaryContainer) >= 4.5f
            )
            assertTrue(
                "onTertiaryContainer contrast failed for $theme: ${contrastRatio(scheme.onTertiaryContainer, scheme.tertiaryContainer)}",
                contrastRatio(scheme.onTertiaryContainer, scheme.tertiaryContainer) >= 4.5f
            )
        }
    }

    @Test
    fun `tameSurfaceColor dampens eye-burning neon backgrounds while preserving muted themes`() {
        val neonMagenta = parseHexColor("#FF3ED8")!!
        val neonYellow = parseHexColor("#FFE600")!!
        val neonBlue = parseHexColor("#0022FF")!!
        val earthyBrown = parseHexColor("#9E684E")!!

        val (_, magS, magL) = rgbToHsl(tameSurfaceColor(neonMagenta))
        assertTrue("Neon magenta saturation should be capped, was $magS", magS <= 0.35f)
        assertTrue("Neon magenta should soften to light pastel, was L=$magL", magL >= 0.80f)

        val (_, yelS, yelL) = rgbToHsl(tameSurfaceColor(neonYellow))
        assertTrue("Neon yellow saturation should be capped, was $yelS", yelS <= 0.35f)
        assertTrue("Neon yellow should soften to light cream, was L=$yelL", yelL >= 0.80f)

        val (_, bluS, bluL) = rgbToHsl(tameSurfaceColor(neonBlue))
        assertTrue("Neon blue saturation should be capped, was $bluS", bluS <= 0.35f)
        assertTrue("Dark-leaning neon blue should soften to deep navy, was L=$bluL", bluL <= 0.28f)

        val (_, brnS, brnL) = rgbToHsl(tameSurfaceColor(earthyBrown))
        assertTrue("Earthy brown should remain warm and muted, was S=$brnS", brnS in 0.24f..0.34f)
        assertTrue("Earthy brown lightness should stay faithful, was L=$brnL", brnL in 0.42f..0.50f)
    }

    @Test
    fun `withGamePageTheme adapts bright pages for dark mode and dark pages for light mode`() {
        val brightWhiteTheme = GamePageTheme(
            backgroundColorHex = "#FFFFFF",
            surfaceColorHex = "#FFF8E7",
            textColorHex = "#222222",
            accentColorHex = "#FF3ED8"
        )
        val darkBlackTheme = GamePageTheme(
            backgroundColorHex = "#08080A",
            surfaceColorHex = "#101218",
            textColorHex = "#EEEEEE",
            accentColorHex = "#4488FF"
        )

        val darkModeOnBrightPage = KitschDarkColorScheme.withGamePageTheme(brightWhiteTheme)
        val (_, _, darkL) = rgbToHsl(darkModeOnBrightPage.surface)
        assertTrue("Dark mode should keep bright game pages dark, was L=$darkL", darkL <= 0.22f)
        assertTrue(
            "Dark mode onSurface contrast failed: ${contrastRatio(darkModeOnBrightPage.onSurface, darkModeOnBrightPage.surface)}",
            contrastRatio(darkModeOnBrightPage.onSurface, darkModeOnBrightPage.surface) >= 4.5f
        )

        val lightModeOnDarkPage = KitschLightColorScheme.withGamePageTheme(darkBlackTheme)
        val (_, _, lightL) = rgbToHsl(lightModeOnDarkPage.surface)
        assertTrue("Light mode should lift dark game pages into soft light surfaces, was L=$lightL", lightL >= 0.80f)
        assertTrue(
            "Light mode onSurface contrast failed: ${contrastRatio(lightModeOnDarkPage.onSurface, lightModeOnDarkPage.surface)}",
            contrastRatio(lightModeOnDarkPage.onSurface, lightModeOnDarkPage.surface) >= 4.5f
        )
    }
}
