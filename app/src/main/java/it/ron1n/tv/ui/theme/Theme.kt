package it.ron1n.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import it.ron1n.tv.R

/** I colori del kit Apple tvOS UI (scuro), come in c0n50le. Nessun rosso. */
object TvColors {
    val Backdrop = Color(0xFF000000)
    val Text = Color(0xFFFFFFFF)
    val TextSecondary = Color(0x99FFFFFF)
    val TextTertiary = Color(0x59FFFFFF)
    val Focus = Color(0xE5FFFFFF)
    val FocusText = Color(0xFF000000)
    val Control = Color(0xFF3A3A3C)
    val Separator = Color(0x26FFFFFF)
    val Scrim = Color(0x80000000)
}

/** Inter (variabile) al posto di SF Pro. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun inter(weight: FontWeight) = Font(
    resId = R.font.inter,
    weight = weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
)

val Inter = FontFamily(
    inter(FontWeight.Normal),
    inter(FontWeight.Medium),
    inter(FontWeight.SemiBold),
    inter(FontWeight.Bold),
)

/** Le misure del kit (1920×1080) dimezzate: la TV ragiona a 960×540 dp. */
object TvType {
    val LargeTitle = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 38.sp, color = TvColors.Text)
    val Title = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, color = TvColors.Text)
    val Headline = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, color = TvColors.Text)
    val Body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp, color = TvColors.Text)
    val Tab = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = TvColors.Text)
    val Caption = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 12.sp, color = TvColors.TextSecondary)
}

@Composable
fun RonTvTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = TvColors.Backdrop,
            surface = TvColors.Backdrop,
            onBackground = TvColors.Text,
            onSurface = TvColors.Text,
            primary = TvColors.Focus,
            onPrimary = TvColors.FocusText,
        ),
        typography = Typography(
            bodyLarge = TvType.Body,
            bodyMedium = TvType.Body,
            titleLarge = TvType.Title,
            headlineMedium = TvType.LargeTitle,
            labelLarge = TvType.Tab,
        ),
        content = content,
    )
}
