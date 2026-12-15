package com.example.ui.theme

import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.AnimationStyle
import com.example.data.model.CornerStyle
import com.example.data.model.FontChoice
import com.example.data.model.MotionIntensity
import com.example.data.model.SurfaceStyle
import com.example.data.model.ThemePreset
import com.example.data.model.TrackListDensity
import com.example.playback.ArtworkPaletteColors

val LocalAmbientColor = compositionLocalOf { AmberAccent }
val LocalArtworkPalette = compositionLocalOf {
    ArtworkPaletteColors(
        primaryGlow = AmberAccent,
        secondaryGlow = Color(0xFF3E2912),
        surfaceTint = GraphiteSurfaceElevated
    )
}
val LocalReducedMotion = compositionLocalOf { false }
val LocalMotionIntensity = compositionLocalOf { MotionIntensity.FULL }
val LocalSurfaceStyle = compositionLocalOf { SurfaceStyle.LIQUID_GLASS }
val LocalAnimationStyle = compositionLocalOf { AnimationStyle.LIQUID_SPRING }
val LocalEcoMode = compositionLocalOf { false }
val LocalAppInForeground = compositionLocalOf { true }
val LocalCornerScale = compositionLocalOf { 1.0f }
val LocalTrackListDensity = compositionLocalOf { TrackListDensity.COMFORTABLE }
val LocalUseCoverColorEverywhere = compositionLocalOf { false }

@Composable
fun scaledCorner(base: Dp): Dp = (base * LocalCornerScale.current).coerceAtLeast(3.dp)

private data class PaletteTokens(
    val accent: Color,
    val bg: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceHighest: Color,
    val surfaceActive: Color,
    val secondaryGlow: Color
)

private fun resolvePaletteTokens(preset: ThemePreset): PaletteTokens = when (preset) {
    ThemePreset.YANDEX_AMBER -> PaletteTokens(
        accent = YandexYellowAccent,
        bg = Color(0xFF0B0B0D),
        surface = Color(0xFF141418),
        surfaceElevated = Color(0xFF1C1C22),
        surfaceHighest = Color(0xFF25252D),
        surfaceActive = Color(0xFF2F2F39),
        secondaryGlow = Color(0xFF3B3008)
    )
    ThemePreset.DYNAMIC_AMBER -> PaletteTokens(
        accent = AmberAccent,
        bg = GraphiteBg,
        surface = GraphiteSurface,
        surfaceElevated = GraphiteSurfaceElevated,
        surfaceHighest = GraphiteSurfaceHighest,
        surfaceActive = GraphiteSurfaceActive,
        secondaryGlow = Color(0xFF3A2714)
    )
    ThemePreset.LIQUID_GLASS -> PaletteTokens(
        accent = LiquidCrystalAccent,
        bg = LiquidBg,
        surface = LiquidSurface,
        surfaceElevated = LiquidSurfaceElevated,
        surfaceHighest = LiquidSurfaceHighest,
        surfaceActive = LiquidSurfaceActive,
        secondaryGlow = Color(0xFF132A45)
    )
    ThemePreset.AMOLED_PURE -> PaletteTokens(
        accent = AmoledIceAccent,
        bg = AmoledBg,
        surface = AmoledSurface,
        surfaceElevated = AmoledSurfaceElevated,
        surfaceHighest = AmoledSurfaceHighest,
        surfaceActive = AmoledSurfaceActive,
        secondaryGlow = Color(0xFF1B2029)
    )
    ThemePreset.DEEP_OCEAN -> PaletteTokens(
        accent = DeepOceanAccent,
        bg = Color(0xFF060E16),
        surface = Color(0xFF0D1824),
        surfaceElevated = Color(0xFF142334),
        surfaceHighest = Color(0xFF1D3047),
        surfaceActive = Color(0xFF263E5C),
        secondaryGlow = Color(0xFF0D2E4A)
    )
    ThemePreset.MIDNIGHT_EMERALD -> PaletteTokens(
        accent = EmeraldAccent,
        bg = Color(0xFF07110D),
        surface = Color(0xFF0E1B16),
        surfaceElevated = Color(0xFF152720),
        surfaceHighest = Color(0xFF1E352B),
        surfaceActive = Color(0xFF274538),
        secondaryGlow = Color(0xFF0D3326)
    )
    ThemePreset.SAKURA_DUSK -> PaletteTokens(
        accent = SakuraAccent,
        bg = Color(0xFF120B11),
        surface = Color(0xFF1B121A),
        surfaceElevated = Color(0xFF261A25),
        surfaceHighest = Color(0xFF332332),
        surfaceActive = Color(0xFF422E40),
        secondaryGlow = Color(0xFF3F1630)
    )
    ThemePreset.SUNSET_AMBER -> PaletteTokens(
        accent = SunsetAccent,
        bg = Color(0xFF140D0A),
        surface = Color(0xFF1E1510),
        surfaceElevated = Color(0xFF291D16),
        surfaceHighest = Color(0xFF36261E),
        surfaceActive = Color(0xFF453127),
        secondaryGlow = Color(0xFF43210D)
    )
    ThemePreset.CRIMSON_VELVET -> PaletteTokens(
        accent = CrimsonAccent,
        bg = Color(0xFF13090C),
        surface = Color(0xFF1D1014),
        surfaceElevated = Color(0xFF29171D),
        surfaceHighest = Color(0xFF372027),
        surfaceActive = Color(0xFF472A33),
        secondaryGlow = Color(0xFF441422)
    )
    ThemePreset.ARCTIC_SLATE -> PaletteTokens(
        accent = ArcticSlateAccent,
        bg = Color(0xFF0B0E13),
        surface = Color(0xFF131820),
        surfaceElevated = Color(0xFF1C232E),
        surfaceHighest = Color(0xFF262F3D),
        surfaceActive = Color(0xFF313D4F),
        secondaryGlow = Color(0xFF1E293B)
    )
    ThemePreset.GRAPHITE_AMBER -> PaletteTokens(
        accent = StrictAmberAccent,
        bg = GraphiteBg,
        surface = GraphiteSurface,
        surfaceElevated = GraphiteSurfaceElevated,
        surfaceHighest = GraphiteSurfaceHighest,
        surfaceActive = GraphiteSurfaceActive,
        secondaryGlow = Color(0xFF2E2212)
    )
    ThemePreset.GRAPHITE_TEAL -> PaletteTokens(
        accent = TealAccent,
        bg = GraphiteBg,
        surface = GraphiteSurface,
        surfaceElevated = GraphiteSurfaceElevated,
        surfaceHighest = GraphiteSurfaceHighest,
        surfaceActive = GraphiteSurfaceActive,
        secondaryGlow = Color(0xFF103130)
    )
}

/**
 * Reusable Liquid Glass / Graphite / AMOLED surface modifier with specular top highlight rim.
 * Automatically downgrades to a lightweight flat translucent surface in Eco-Mode to save GPU/battery.
 */
fun Modifier.qwstursGlassSurface(
    shape: Shape,
    elevated: Boolean = false,
    accentTint: Color? = null
): Modifier = composed {
    val surfaceStyle = LocalSurfaceStyle.current
    val ecoMode = LocalEcoMode.current
    val useCoverColor = LocalUseCoverColorEverywhere.current
    val scheme = MaterialTheme.colorScheme
    val tint = accentTint ?: scheme.primary

    when {
        surfaceStyle == SurfaceStyle.AMOLED -> {
            val baseFill = if (elevated) AmoledSurfaceElevated else AmoledSurface
            val fill = if (useCoverColor) {
                lerp(baseFill, tint, if (elevated) 0.14f else 0.09f)
            } else {
                baseFill
            }
            val borderColor = if (useCoverColor) {
                lerp(HairlineWhite, tint, 0.35f).copy(alpha = 0.22f)
            } else {
                HairlineWhite.copy(alpha = 0.14f)
            }
            this
                .clip(shape)
                .background(fill, shape)
                .border(0.75.dp, borderColor, shape)
        }

        surfaceStyle == SurfaceStyle.LIQUID_GLASS && !ecoMode -> {
            val topColor = lerp(
                if (elevated) scheme.surfaceContainerHigh else scheme.surfaceContainer,
                tint,
                0.08f
            ).copy(alpha = if (elevated) 0.78f else 0.66f)
            val bottomColor = lerp(
                scheme.surfaceContainerLow,
                Color.Black,
                0.22f
            ).copy(alpha = if (elevated) 0.86f else 0.78f)

            val specularBorder = Brush.verticalGradient(
                colors = listOf(
                    GlassTopHighlight,
                    tint.copy(alpha = 0.14f),
                    GlassBottomRim
                )
            )
            this
                .clip(shape)
                .background(
                    brush = Brush.verticalGradient(listOf(topColor, bottomColor)),
                    shape = shape
                )
                .border(1.dp, specularBorder, shape)
        }

        surfaceStyle == SurfaceStyle.LIQUID_GLASS && ecoMode -> {
            val fill = (if (elevated) scheme.surfaceContainer else scheme.surfaceContainerLow)
                .copy(alpha = 0.88f)
            this
                .clip(shape)
                .background(fill, shape)
                .border(0.75.dp, HairlineWhite.copy(alpha = 0.16f), shape)
        }

        else -> {
            val fill = if (elevated) scheme.surfaceContainer else scheme.surfaceContainerLow
            this
                .clip(shape)
                .background(fill, shape)
                .border(0.75.dp, HairlineSubtle, shape)
        }
    }
}

@Composable
fun QwstursTheme(
    themePreset: ThemePreset = ThemePreset.LIQUID_GLASS,
    surfaceStyle: SurfaceStyle = SurfaceStyle.LIQUID_GLASS,
    animationStyle: AnimationStyle = AnimationStyle.LIQUID_SPRING,
    customAccentHex: Long? = null,
    ecoModeEnabled: Boolean = false,
    appInForeground: Boolean = true,
    fontChoice: FontChoice = FontChoice.PLUS_JAKARTA,
    dynamicCoverColor: Color? = null,
    artworkPalette: ArtworkPaletteColors? = null,
    motionIntensity: MotionIntensity = MotionIntensity.FULL,
    uiScale: Float = 1.0f,
    cornerStyle: CornerStyle = CornerStyle.BALANCED,
    trackListDensity: TrackListDensity = TrackListDensity.COMFORTABLE,
    useCoverColorEverywhere: Boolean = false,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemReducedMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
    val reducedMotion = systemReducedMotion ||
        ecoModeEnabled ||
        animationStyle == AnimationStyle.MINIMAL ||
        motionIntensity == MotionIntensity.MINIMAL

    val animDuration = when {
        reducedMotion -> 0
        animationStyle == AnimationStyle.CRISP_M3 -> 240
        else -> 460
    }

    val tokens = remember(themePreset) { resolvePaletteTokens(themePreset) }
    val baseResolvedAccent = remember(customAccentHex, tokens) {
        customAccentHex?.let { Color(it.toInt() or (0xFF shl 24)) } ?: tokens.accent
    }
    val coverAccent = artworkPalette?.primaryGlow ?: dynamicCoverColor
    val resolvedAccent = if (useCoverColorEverywhere && coverAccent != null) {
        coverAccent
    } else {
        baseResolvedAccent
    }

    val targetPrimaryGlow = when {
        useCoverColorEverywhere && coverAccent != null -> coverAccent
        themePreset == ThemePreset.DYNAMIC_AMBER -> coverAccent ?: resolvedAccent
        themePreset == ThemePreset.LIQUID_GLASS -> if (customAccentHex != null) resolvedAccent
        else artworkPalette?.primaryGlow?.let { lerp(it, tokens.accent, 0.45f) } ?: tokens.accent
        else -> resolvedAccent
    }
    val targetSecondaryGlow = when {
        useCoverColorEverywhere -> artworkPalette?.secondaryGlow ?: lerp(tokens.secondaryGlow, resolvedAccent, 0.36f)
        themePreset == ThemePreset.DYNAMIC_AMBER -> artworkPalette?.secondaryGlow ?: tokens.secondaryGlow
        else -> lerp(tokens.secondaryGlow, resolvedAccent, 0.22f)
    }
    val targetSurfaceTint = when {
        useCoverColorEverywhere -> artworkPalette?.surfaceTint ?: lerp(tokens.surfaceElevated, resolvedAccent, 0.20f)
        themePreset == ThemePreset.DYNAMIC_AMBER -> artworkPalette?.surfaceTint ?: tokens.surfaceElevated
        else -> tokens.surfaceElevated
    }

    val animatedPrimary by animateColorAsState(
        targetValue = targetPrimaryGlow,
        animationSpec = tween(durationMillis = animDuration),
        label = "ambientPrimary"
    )
    val animatedSecondary by animateColorAsState(
        targetValue = targetSecondaryGlow,
        animationSpec = tween(durationMillis = animDuration),
        label = "ambientSecondary"
    )
    val animatedSurfaceTint by animateColorAsState(
        targetValue = targetSurfaceTint,
        animationSpec = tween(durationMillis = animDuration),
        label = "ambientSurfaceTint"
    )

    val animatedPalette = remember(animatedPrimary, animatedSecondary, animatedSurfaceTint) {
        ArtworkPaletteColors(
            primaryGlow = animatedPrimary,
            secondaryGlow = animatedSecondary,
            surfaceTint = animatedSurfaceTint
        )
    }

    // Apply SurfaceStyle base layers (AMOLED forces true black, Graphite uses neutral graphite, Liquid Glass uses tinted deep canvas)
    val baseBg = when {
        surfaceStyle == SurfaceStyle.AMOLED || themePreset == ThemePreset.AMOLED_PURE -> AmoledBg
        surfaceStyle == SurfaceStyle.GRAPHITE -> GraphiteBg
        else -> tokens.bg
    }
    val baseSurfaceLow = when {
        surfaceStyle == SurfaceStyle.AMOLED || themePreset == ThemePreset.AMOLED_PURE -> AmoledSurface
        surfaceStyle == SurfaceStyle.GRAPHITE -> GraphiteSurface
        else -> tokens.surface
    }
    val baseSurfaceMed = when {
        surfaceStyle == SurfaceStyle.AMOLED || themePreset == ThemePreset.AMOLED_PURE -> AmoledSurfaceElevated
        surfaceStyle == SurfaceStyle.GRAPHITE -> GraphiteSurfaceElevated
        else -> tokens.surfaceElevated
    }
    val baseSurfaceHigh = when {
        surfaceStyle == SurfaceStyle.AMOLED || themePreset == ThemePreset.AMOLED_PURE -> AmoledSurfaceHighest
        surfaceStyle == SurfaceStyle.GRAPHITE -> GraphiteSurfaceHighest
        else -> tokens.surfaceHighest
    }
    val baseSurfaceHighest = when {
        surfaceStyle == SurfaceStyle.AMOLED || themePreset == ThemePreset.AMOLED_PURE -> AmoledSurfaceActive
        surfaceStyle == SurfaceStyle.GRAPHITE -> GraphiteSurfaceActive
        else -> tokens.surfaceActive
    }

    val isPureAmoled = surfaceStyle == SurfaceStyle.AMOLED || themePreset == ThemePreset.AMOLED_PURE
    val bgColor = if (useCoverColorEverywhere) {
        lerp(baseBg, animatedSurfaceTint, if (isPureAmoled) 0.08f else 0.16f)
    } else {
        baseBg
    }
    val surfaceLow = if (useCoverColorEverywhere) {
        lerp(baseSurfaceLow, animatedSurfaceTint, if (isPureAmoled) 0.12f else 0.21f)
    } else {
        baseSurfaceLow
    }
    val surfaceMed = if (useCoverColorEverywhere) {
        lerp(baseSurfaceMed, animatedSurfaceTint, if (isPureAmoled) 0.18f else 0.24f)
    } else {
        baseSurfaceMed
    }
    val surfaceHigh = if (useCoverColorEverywhere) {
        lerp(baseSurfaceHigh, animatedPrimary, if (isPureAmoled) 0.15f else 0.19f)
    } else {
        baseSurfaceHigh
    }
    val surfaceHighest = if (useCoverColorEverywhere) {
        lerp(baseSurfaceHighest, animatedPrimary, if (isPureAmoled) 0.20f else 0.24f)
    } else {
        baseSurfaceHighest
    }

    val onPrimaryColor = if (resolvedAccent.luminance() > 0.42f) Color(0xFF0A0C10) else Color(0xFFF8FAFC)
    val primaryContainerColor = lerp(surfaceMed, resolvedAccent, 0.24f)
    val onPrimaryContainerColor = lerp(resolvedAccent, Color.White, 0.62f)

    val colorScheme = remember(
        resolvedAccent,
        animatedPrimary,
        bgColor,
        surfaceLow,
        surfaceMed,
        surfaceHigh,
        surfaceHighest,
        onPrimaryColor,
        primaryContainerColor,
        onPrimaryContainerColor
    ) {
        darkColorScheme(
            primary = resolvedAccent,
            onPrimary = onPrimaryColor,
            primaryContainer = primaryContainerColor,
            onPrimaryContainer = onPrimaryContainerColor,
            secondary = animatedPrimary,
            onSecondary = TextPrimary,
            background = bgColor,
            onBackground = TextPrimary,
            surface = surfaceLow,
            onSurface = TextPrimary,
            surfaceVariant = surfaceMed,
            onSurfaceVariant = TextSecondary,
            surfaceContainerLowest = bgColor,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = surfaceMed,
            surfaceContainerHigh = surfaceHigh,
            surfaceContainerHighest = surfaceHighest,
            outline = HairlineWhite,
            outlineVariant = HairlineSubtle,
            error = ErrorRed,
            errorContainer = ErrorContainerDark
        )
    }

    val typography = remember(fontChoice) { buildTypography(fontChoice) }
    val baseDensity = LocalDensity.current
    val scaledDensity = remember(baseDensity, uiScale) {
        val factor = uiScale.coerceIn(0.85f, 1.25f)
        Density(density = baseDensity.density * factor, fontScale = baseDensity.fontScale)
    }

    CompositionLocalProvider(
        LocalDensity provides scaledDensity,
        LocalAmbientColor provides animatedPrimary,
        LocalArtworkPalette provides animatedPalette,
        LocalReducedMotion provides reducedMotion,
        LocalMotionIntensity provides motionIntensity,
        LocalSurfaceStyle provides surfaceStyle,
        LocalAnimationStyle provides animationStyle,
        LocalEcoMode provides ecoModeEnabled,
        LocalAppInForeground provides appInForeground,
        LocalCornerScale provides cornerStyle.multiplier,
        LocalTrackListDensity provides trackListDensity,
        LocalUseCoverColorEverywhere provides useCoverColorEverywhere
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
