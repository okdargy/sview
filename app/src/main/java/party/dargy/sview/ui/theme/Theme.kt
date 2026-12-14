package party.dargy.sview.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import party.dargy.sview.R

private val LyricsFontFamily = FontFamily(
    Font(R.font.lyrics_regular, FontWeight.Normal),
    Font(R.font.lyrics_medium, FontWeight.Medium),
    Font(R.font.lyrics_semibold, FontWeight.SemiBold),
    Font(R.font.lyrics_bold, FontWeight.Bold),
)

private val Typography = Typography(
    bodyLarge = TextStyle(fontFamily = LyricsFontFamily, fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.5.sp)
)

@Composable
fun SviewTheme(content: @Composable () -> Unit) {
    MaterialTheme(typography = Typography, content = content)
}
