package com.audioh.app

import android.content.SharedPreferences
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min

enum class ThemeMode { AUTO, DARK, LIGHT }

enum class CornerStyle(val label: String, val radius: Int) {
    COMPACT("Compacto", 12),
    SOFT("Suave", 18),
    ROUND("Redondo", 24)
}

/**
 * Perfiles de color adaptados de Crimson.Hov. El perfil tiñe las superficies
 * y es independiente del acento, igual que en la app de referencia.
 */
enum class ThemeProfile(
    val label: String,
    val hint: String,
    val darkBackground: Long,
    val darkSurface: Long,
    val darkSurface2: Long,
    val darkBorder: Long,
    val lightBackground: Long,
    val lightSurface: Long,
    val lightSurface2: Long,
    val lightBorder: Long
) {
    ORIGINAL(
        "Original", "Grises neutros, el aspecto de siempre.",
        0xFF08090D, 0xFF10131B, 0xFF161A24, 0xFF242A38,
        0xFFF5F6FA, 0xFFFFFFFF, 0xFFEDF0F6, 0xFFD7DCE8
    ),
    MIDNIGHT(
        "Midnight", "Fondos casi negros, sin color añadido.",
        0xFF05060A, 0xFF0B0D13, 0xFF11141C, 0xFF1B1F2A,
        0xFFF1F2F6, 0xFFFBFBFD, 0xFFE8EAF1, 0xFFD2D6E0
    ),
    AMETHYST(
        "Amethyst", "Grises inclinados hacia el morado.",
        0xFF0B0712, 0xFF140E1E, 0xFF1B1428, 0xFF2D2340,
        0xFFF7F4FB, 0xFFFFFFFF, 0xFFEEE8F7, 0xFFDCCFE9
    ),
    ROSEWOOD(
        "Rosewood", "Un rosa oscuro, cálido y apagado.",
        0xFF12080C, 0xFF1B0E14, 0xFF23131C, 0xFF3A2230,
        0xFFFBF4F7, 0xFFFFFFFF, 0xFFF5E9EF, 0xFFE8D1DB
    ),
    EMBER(
        "Ember", "Naranja quemado sobre grises profundos.",
        0xFF120B07, 0xFF1B110B, 0xFF24170F, 0xFF3B2A1C,
        0xFFFBF6F2, 0xFFFFFFFF, 0xFFF3EAE3, 0xFFE5D5C8
    ),
    FOREST(
        "Forest", "Verde bosque, sobrio y natural.",
        0xFF07110C, 0xFF0C1812, 0xFF11211A, 0xFF1D3428,
        0xFFF3F8F5, 0xFFFFFFFF, 0xFFE8F1EC, 0xFFCFE0D6
    ),
    ABYSS(
        "Abyss", "Azul profundo, como una noche clara.",
        0xFF071019, 0xFF0B1824, 0xFF10202F, 0xFF1C344A,
        0xFFF2F6FA, 0xFFFFFFFF, 0xFFE6EDF4, 0xFFCEDAE6
    ),
    AMBER(
        "Amber", "Amarillo cálido, sin perder el contraste.",
        0xFF110E07, 0xFF1A1509, 0xFF231D0F, 0xFF3A311C,
        0xFFFAF8F0, 0xFFFFFFFF, 0xFFF1ECDD, 0xFFE2D8C0
    ),
    CREEPER(
        "Creeper", "Verde ácido con superficies muy oscuras.",
        0xFF0A1206, 0xFF111B0B, 0xFF17260F, 0xFF2A4020,
        0xFFF4F9F0, 0xFFFFFFFF, 0xFFE9F2E3, 0xFFD2E2C8
    )
}

private const val PREFS_THEME = "ui_theme"
private const val PREFS_PROFILE = "ui_profile"
private const val PREFS_ACCENT = "accent_rgb"
private const val PREFS_BRIGHTNESS = "ui_brightness"
private const val PREFS_CORNERS = "ui_corners"
private const val PREFS_ANIMATIONS = "ui_animations"

const val DEFAULT_ACCENT_ARGB: Int = -53435 // #FF2F45
val ACCENT_PRESETS: IntArray = intArrayOf(
    0xFFFF2F45.toInt(),
    0xFFF5B301.toInt(),
    0xFF9146FF.toInt(),
    0xFF43B581.toInt(),
    0xFFFF4F9D.toInt(),
    0xFF3B82F6.toInt(),
    0xFFA0522D.toInt(),
    0xFFE7E9F0.toInt()
)

data class AppearanceSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val profile: ThemeProfile = ThemeProfile.ORIGINAL,
    val accentArgb: Int = DEFAULT_ACCENT_ARGB,
    val brightness: Int = 100,
    val corners: CornerStyle = CornerStyle.COMPACT,
    val animations: Boolean = true
) {
    val accent: Color get() = Color(accentArgb)

    fun save(prefs: SharedPreferences) {
        prefs.edit()
            .putString(PREFS_THEME, themeMode.name)
            .putString(PREFS_PROFILE, profile.name)
            .putInt(PREFS_ACCENT, accentArgb)
            .putInt(PREFS_BRIGHTNESS, brightness)
            .putString(PREFS_CORNERS, corners.name)
            .putBoolean(PREFS_ANIMATIONS, animations)
            .apply()
    }

    companion object {
        fun load(prefs: SharedPreferences): AppearanceSettings {
            val theme = runCatching {
                ThemeMode.valueOf(prefs.getString(PREFS_THEME, ThemeMode.DARK.name)!!)
            }.getOrDefault(ThemeMode.DARK)
            val profile = runCatching {
                ThemeProfile.valueOf(prefs.getString(PREFS_PROFILE, ThemeProfile.ORIGINAL.name)!!)
            }.getOrDefault(ThemeProfile.ORIGINAL)
            val corners = runCatching {
                CornerStyle.valueOf(prefs.getString(PREFS_CORNERS, CornerStyle.COMPACT.name)!!)
            }.getOrDefault(CornerStyle.COMPACT)
            return AppearanceSettings(
                themeMode = theme,
                profile = profile,
                accentArgb = prefs.getInt(PREFS_ACCENT, DEFAULT_ACCENT_ARGB),
                brightness = prefs.getInt(PREFS_BRIGHTNESS, 100).coerceIn(60, 140),
                corners = corners,
                animations = prefs.getBoolean(PREFS_ANIMATIONS, true)
            )
        }
    }
}

data class AudioHPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surface2: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val green: Color,
    val amber: Color,
    val corner: Dp,
    val heroCorner: Dp,
    val controlCorner: Dp,
    val tileCorner: Dp,
    val profile: ThemeProfile
)

val LocalAudioHPalette = staticCompositionLocalOf {
    AudioHPalette(
        isDark = true,
        background = Color(0xFF08090D),
        surface = Color(0xFF10131B),
        surface2 = Color(0xFF161A24),
        border = Color(0xFF242A38),
        text = Color(0xFFF5F6FA),
        muted = Color(0xFF7C8498),
        accent = Color(DEFAULT_ACCENT_ARGB),
        onAccent = Color.White,
        green = Color(0xFF4ADE80),
        amber = Color(0xFFFBBF24),
        corner = 12.dp,
        heroCorner = 18.dp,
        controlCorner = 10.dp,
        tileCorner = 10.dp,
        profile = ThemeProfile.ORIGINAL
    )
}

val LocalMotionEnabled = staticCompositionLocalOf { true }

private fun adjusted(color: Color, brightness: Int): Color {
    if (brightness == 100) return color
    val amount = min(0.18f, (abs(brightness - 100) / 100f) * 0.45f)
    val target = if (brightness > 100) Color.White else Color.Black
    return lerp(color, target, amount)
}

private fun onAccentColor(accent: Color): Color =
    if (accent.luminance() > 0.58f) Color(0xFF111318) else Color.White

fun buildAudioHPalette(settings: AppearanceSettings, dark: Boolean): AudioHPalette {
    val profile = settings.profile
    val bg = adjusted(
        Color(if (dark) profile.darkBackground else profile.lightBackground),
        settings.brightness
    )
    val surfaceBase = adjusted(
        Color(if (dark) profile.darkSurface else profile.lightSurface),
        settings.brightness
    )
    val surface2Base = adjusted(
        Color(if (dark) profile.darkSurface2 else profile.lightSurface2),
        settings.brightness
    )
    val borderBase = adjusted(
        Color(if (dark) profile.darkBorder else profile.lightBorder),
        settings.brightness
    )
    val corner = settings.corners.radius.dp
    return AudioHPalette(
        isDark = dark,
        background = bg,
        surface = surfaceBase,
        surface2 = surface2Base,
        border = borderBase,
        text = Color(if (dark) 0xFFF5F6FA else 0xFF11131A),
        muted = Color(if (dark) 0xFF9AA0AC else 0xFF5C6270),
        accent = settings.accent,
        onAccent = onAccentColor(settings.accent),
        green = Color(0xFF4ADE80),
        amber = Color(0xFFFBBF24),
        corner = corner,
        heroCorner = (corner.value + 6).dp,
        controlCorner = (corner.value - 2).coerceAtLeast(8f).dp,
        tileCorner = (corner.value - 2).coerceAtLeast(8f).dp,
        profile = profile
    )
}

@Composable
fun AudioHTheme(settings: AppearanceSettings, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.themeMode) {
        ThemeMode.AUTO -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val palette = remember(settings, dark) { buildAudioHPalette(settings, dark) }
    val font = remember {
        FontFamily(
            Font(R.font.manrope_400, weight = FontWeight.Normal),
            Font(R.font.manrope_500, weight = FontWeight.Medium),
            Font(R.font.manrope_600, weight = FontWeight.SemiBold),
            Font(R.font.manrope_700, weight = FontWeight.Bold),
            Font(R.font.manrope_800, weight = FontWeight.Black)
        )
    }
    val base = Typography()
    val typography = Typography(
        displayLarge = base.displayLarge.copy(fontFamily = font),
        displayMedium = base.displayMedium.copy(fontFamily = font),
        displaySmall = base.displaySmall.copy(fontFamily = font),
        headlineLarge = base.headlineLarge.copy(fontFamily = font),
        headlineMedium = base.headlineMedium.copy(fontFamily = font),
        headlineSmall = base.headlineSmall.copy(fontFamily = font),
        titleLarge = base.titleLarge.copy(fontFamily = font),
        titleMedium = base.titleMedium.copy(fontFamily = font),
        titleSmall = base.titleSmall.copy(fontFamily = font),
        bodyLarge = base.bodyLarge.copy(fontFamily = font),
        bodyMedium = base.bodyMedium.copy(fontFamily = font),
        bodySmall = base.bodySmall.copy(fontFamily = font),
        labelLarge = base.labelLarge.copy(fontFamily = font),
        labelMedium = base.labelMedium.copy(fontFamily = font),
        labelSmall = base.labelSmall.copy(fontFamily = font)
    )
    val radius = settings.corners.radius.dp
    val shapes = Shapes(
        extraSmall = RoundedCornerShape((radius.value - 4).coerceAtLeast(6f).dp),
        small = RoundedCornerShape((radius.value - 2).coerceAtLeast(8f).dp),
        medium = RoundedCornerShape(radius),
        large = RoundedCornerShape((radius.value + 6).dp),
        extraLarge = RoundedCornerShape((radius.value + 10).dp)
    )
    val scheme = if (dark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.background,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surface2,
            onSurfaceVariant = palette.muted,
            outline = palette.border,
            error = Color(0xFFFF6B7A)
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            background = palette.background,
            onBackground = palette.text,
            surface = palette.surface,
            onSurface = palette.text,
            surfaceVariant = palette.surface2,
            onSurfaceVariant = palette.muted,
            outline = palette.border,
            error = Color(0xFFB3263A)
        )
    }
    MaterialTheme(colorScheme = scheme, typography = typography, shapes = shapes) {
        CompositionLocalProvider(
            LocalAudioHPalette provides palette,
            LocalMotionEnabled provides settings.animations,
            LocalTextStyle provides TextStyle(fontFamily = font, color = palette.text)
        ) {
            content()
        }
    }
}
