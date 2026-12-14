package party.dargy.sview

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette

val DefaultBackgroundColors = listOf(
    Color(0xFF0E1217),
    Color(0xFF16202A),
    Color(0xFF243445),
    Color(0xFF3A536C),
    Color(0xFF6582A4)
)

val DefaultForeground = Color(0xFFF7F7F7)

fun extractPaletteColors(bitmap: Bitmap): List<Color> {
    val palette = Palette.from(bitmap).clearFilters().generate()
    val swatches = with(palette) {
        listOfNotNull(
            dominantSwatch, vibrantSwatch, darkVibrantSwatch, lightVibrantSwatch,
            mutedSwatch, darkMutedSwatch, lightMutedSwatch
        )
    }.distinctBy { it.rgb }.sortedByDescending { it.population }
    return (swatches.map { Color(it.rgb) } + DefaultBackgroundColors).take(5)
}

private const val EQUAL_CONTRAST_LUMINANCE = 0.179
private const val MIN_TEXT_CONTRAST = 7.0
private const val MAX_TEXT_SATURATION = 0.6f
private const val LIGHTNESS_STEPS = 40
private val DarkForeground = Color(0xFF0D0D0D)

fun pickForeground(bgColors: List<Color>): Color {
    val behindText = bgColors.drop(1).take(2).ifEmpty { bgColors }
    val background = behindText.map { it.toArgb() }.reduce { a, b -> ColorUtils.blendARGB(a, b, 0.5f) }
    val useDarkText = Color(background).luminance() > EQUAL_CONTRAST_LUMINANCE
    val accent = bgColors.maxBy { it.hsl()[1] }.hsl()
    val saturation = accent[1].coerceAtMost(MAX_TEXT_SATURATION)
    val target = if (useDarkText) 0f else 1f

    return (0..LIGHTNESS_STEPS).asSequence()
        .map { step -> 0.5f + (target - 0.5f) * step / LIGHTNESS_STEPS }
        .map { lightness -> ColorUtils.HSLToColor(floatArrayOf(accent[0], saturation, lightness)) }
        .firstOrNull { ColorUtils.calculateContrast(it, background) >= MIN_TEXT_CONTRAST }
        ?.let(::Color)
        ?: if (useDarkText) DarkForeground else DefaultForeground
}

private fun Color.hsl(): FloatArray = FloatArray(3).also { ColorUtils.colorToHSL(toArgb(), it) }
