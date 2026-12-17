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
private const val MIN_TEXT_CONTRAST = 4.5
private const val MAX_TEXT_SATURATION = 0.6f
private const val LIGHT_TEXT_LIGHTNESS = 0.9f
private const val DARK_TEXT_LIGHTNESS = 0.12f
private const val LIGHTNESS_STEP = 0.02f
private const val BACKGROUND_COLOR_COUNT = 3

fun readableColors(palette: List<Color>): Pair<List<Color>, Color> {
    val useDarkText = palette.take(BACKGROUND_COLOR_COUNT).map { it.luminance() }.average() > EQUAL_CONTRAST_LUMINANCE
    val accent = palette.maxBy { it.hsl()[1] }.hsl()
    val text = hslColor(accent[0], accent[1].coerceAtMost(MAX_TEXT_SATURATION), if (useDarkText) DARK_TEXT_LIGHTNESS else LIGHT_TEXT_LIGHTNESS)
    // AnimatedBlobBackground paints the first three colours everywhere, so each one is pushed away from the text until it reads.
    val background = palette.mapIndexed { i, color ->
        if (i < BACKGROUND_COLOR_COUNT) awayFrom(text, color, if (useDarkText) LIGHTNESS_STEP else -LIGHTNESS_STEP) else color
    }
    return background to text
}

private fun awayFrom(text: Color, color: Color, step: Float): Color {
    val (h, s, l) = color.hsl()
    return generateSequence(l) { (it + step).takeIf { next -> next in 0f..1f } }
        .map { hslColor(h, s, it) }
        .firstOrNull { ColorUtils.calculateContrast(text.toArgb(), it.toArgb()) >= MIN_TEXT_CONTRAST }
        ?: hslColor(h, s, if (step > 0) 1f else 0f)
}

private fun hslColor(h: Float, s: Float, l: Float) = Color(ColorUtils.HSLToColor(floatArrayOf(h, s, l)))

private fun Color.hsl(): FloatArray = FloatArray(3).also { ColorUtils.colorToHSL(toArgb(), it) }
