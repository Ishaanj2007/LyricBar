package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.preferences.FontOption
import java.io.File
import java.util.concurrent.ConcurrentHashMap

val InterFontFamily = FontFamily(Font(R.font.inter))
val PoppinsFontFamily = FontFamily(Font(R.font.poppins))
val MontserratFontFamily = FontFamily(Font(R.font.montserrat))
val LoraFontFamily = FontFamily(Font(R.font.lora))
val RobotoMonoFontFamily = FontFamily(Font(R.font.roboto_mono))
val PlayfairFontFamily = FontFamily(Font(R.font.playfair_display))
val OutfitFontFamily = FontFamily(Font(R.font.outfit))
val RubikFontFamily = FontFamily(Font(R.font.rubik))
val PlusJakartaFontFamily = FontFamily(Font(R.font.plus_jakarta_sans))
val SpaceGroteskFontFamily = FontFamily(Font(R.font.space_grotesk))
val ComfortaaFontFamily = FontFamily(Font(R.font.comfortaa))
val CinzelFontFamily = FontFamily(Font(R.font.cinzel))

/**
 * Returns the specific FontFamily for the lyrics bar according to user selection.
 * Note: App-wide UI typography remains standard system/inter for clean readability.
 */
fun getFontFamily(fontOption: FontOption): FontFamily {
    return when (fontOption) {
        FontOption.SYSTEM -> FontFamily.Default
        FontOption.INTER -> InterFontFamily
        FontOption.POPPINS -> PoppinsFontFamily
        FontOption.MONTSERRAT -> MontserratFontFamily
        FontOption.LORA -> LoraFontFamily
        FontOption.ROBOTO_MONO -> RobotoMonoFontFamily
        FontOption.PLAYFAIR -> PlayfairFontFamily
        FontOption.OUTFIT -> OutfitFontFamily
        FontOption.RUBIK -> RubikFontFamily
        FontOption.PLUS_JAKARTA_SANS -> PlusJakartaFontFamily
        FontOption.SPACE_GROTESK -> SpaceGroteskFontFamily
        FontOption.COMFORTAA -> ComfortaaFontFamily
        FontOption.CINZEL -> CinzelFontFamily
    }
}

fun getLyricsFontFamily(fontOption: FontOption): FontFamily = getFontFamily(fontOption)

private val customFontFamilyCache = ConcurrentHashMap<String, FontFamily>()

/**
 * Resolves the active Compose [FontFamily] for lyrics rendering.
 * Uses a cached file-backed [FontFamily] when [customFontPath] points to an existing file,
 * falling back cleanly to [getFontFamily(fontOption)] when unset or unavailable.
 */
fun resolveLyricsFontFamily(fontOption: FontOption, customFontPath: String?): FontFamily {
    val cleanPath = customFontPath?.trim()?.takeIf { it.isNotEmpty() } ?: return getFontFamily(fontOption)
    val file = File(cleanPath)
    if (!file.isFile || file.length() <= 0L) {
        return getFontFamily(fontOption)
    }
    return customFontFamilyCache.getOrPut(cleanPath) {
        try {
            FontFamily(Font(file))
        } catch (_: Throwable) {
            getFontFamily(fontOption)
        }
    }
}

fun evictCustomFontFamilyCache(customFontPath: String?) {
    if (!customFontPath.isNullOrBlank()) {
        customFontFamilyCache.remove(customFontPath)
    }
}

fun clearCustomFontFamilyCache() {
    customFontFamilyCache.clear()
}

/**
 * Dedicated LyricBar typography system providing clear visual hierarchy
 * between synchronized lyrics and standard application UI controls.
 */
object LyricBarTypography {
    fun activeLyricStyle(
        fontOption: FontOption,
        fontSize: androidx.compose.ui.unit.TextUnit = 18.sp,
        fontWeight: FontWeight = FontWeight.Bold,
        color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
        customFontFamily: FontFamily? = null
    ): TextStyle = TextStyle(
        fontFamily = customFontFamily ?: getFontFamily(fontOption),
        fontWeight = fontWeight,
        fontSize = fontSize,
        lineHeight = (fontSize.value * 1.32f).sp,
        letterSpacing = 0.15.sp,
        color = color
    )

    fun inactiveLyricStyle(
        fontOption: FontOption,
        fontSize: androidx.compose.ui.unit.TextUnit = 16.sp,
        fontWeight: FontWeight = FontWeight.SemiBold,
        color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
        customFontFamily: FontFamily? = null
    ): TextStyle = TextStyle(
        fontFamily = customFontFamily ?: getFontFamily(fontOption),
        fontWeight = fontWeight,
        fontSize = fontSize,
        lineHeight = (fontSize.value * 1.30f).sp,
        letterSpacing = 0.10.sp,
        color = color
    )

    fun contextualLyricStyle(
        fontOption: FontOption,
        fontSize: androidx.compose.ui.unit.TextUnit = 13.sp,
        fontWeight: FontWeight = FontWeight.Normal,
        color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
        customFontFamily: FontFamily? = null
    ): TextStyle = TextStyle(
        fontFamily = customFontFamily ?: getFontFamily(fontOption),
        fontWeight = fontWeight,
        fontSize = fontSize,
        lineHeight = (fontSize.value * 1.28f).sp,
        letterSpacing = 0.20.sp,
        color = color
    )
}

/**
 * Builds the Material 3 app-wide [Typography] using [fontFamily].
 * When [boldTitles] is true, title-level styles ([Typography.titleLarge], [Typography.titleMedium],
 * [Typography.titleSmall]) are promoted to [FontWeight.Bold] while body text, labels, sizes,
 * line heights, and letter spacing remain unchanged.
 */
fun buildAppTypography(
    fontFamily: FontFamily,
    boldTitles: Boolean = false
): Typography {
    // Bundled app fonts are single-weight TTFs where Skia synthesizes bold identically for
    // SemiBold (600) and Bold (700). Using Normal/Medium when OFF and Bold/ExtraBold when ON
    // ensures Bold Titles produces a clear visual difference across every allowed font.
    val headlineWeight = if (boldTitles) FontWeight.ExtraBold else FontWeight.Medium
    val titleWeight = if (boldTitles) FontWeight.Bold else FontWeight.Normal
    return Typography(
        displayLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = headlineWeight,
            fontSize = 36.sp,
            lineHeight = 44.sp,
            letterSpacing = (-0.25).sp
        ),
        headlineLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = headlineWeight,
            fontSize = 30.sp,
            lineHeight = 38.sp,
            letterSpacing = 0.sp
        ),
        headlineMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = headlineWeight,
            fontSize = 24.sp,
            lineHeight = 32.sp,
            letterSpacing = 0.sp
        ),
        headlineSmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = headlineWeight,
            fontSize = 20.sp,
            lineHeight = 28.sp,
            letterSpacing = 0.1.sp
        ),
        titleLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = titleWeight,
            fontSize = 18.sp,
            lineHeight = 26.sp,
            letterSpacing = 0.15.sp
        ),
        titleMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = titleWeight,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.15.sp
        ),
        titleSmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = titleWeight,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.1.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 16.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.25.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.2.sp
        ),
        bodySmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.3.sp
        ),
        labelLarge = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            letterSpacing = 0.1.sp
        ),
        labelMedium = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.4.sp
        ),
        labelSmall = TextStyle(
            fontFamily = fontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            letterSpacing = 0.5.sp
        )
    )
}

/**
 * Resolves the active app-wide [Typography] using the existing font cache and safe fallback.
 */
fun resolveAppTypography(
    fontOption: FontOption,
    customFontPath: String? = null,
    boldTitles: Boolean = false
): Typography = buildAppTypography(
    fontFamily = resolveLyricsFontFamily(fontOption, customFontPath),
    boldTitles = boldTitles
)

/**
 * Default app UI typography (Inter, normal title weights).
 */
val AppStandardTypography = buildAppTypography(InterFontFamily, boldTitles = false)

val Typography = AppStandardTypography

