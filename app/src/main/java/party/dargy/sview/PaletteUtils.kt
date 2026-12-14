package party.dargy.sview

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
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

fun pickForeground(bgColors: List<Color>): Color {
    val avgLum = bgColors.take(3).map { 0.299f * it.red + 0.587f * it.green + 0.114f * it.blue }.average()
    return if (avgLum < 0.6) DefaultForeground else Color(0xFF0D0D0D)
}
