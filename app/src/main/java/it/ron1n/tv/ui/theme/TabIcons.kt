package it.ron1n.tv.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Icone lineari nello stile di SF Symbols (tratto tondo, 24×24), disegnate qui: niente librerie di icone.
 * Il colore lo dà il chiamante (tint), il tratto resta nero nel vettore.
 */
object TabIcons {
    val Home = lineIcon("home", "M4 10.5 L12 4 L20 10.5", "M6 9 V19 a1 1 0 0 0 1 1 H10 V14 H14 V20 H17 a1 1 0 0 0 1 -1 V9")
    val Film = lineIcon(
        "film",
        "M5 4 H19 a1 1 0 0 1 1 1 V19 a1 1 0 0 1 -1 1 H5 a1 1 0 0 1 -1 -1 V5 a1 1 0 0 1 1 -1 Z",
        "M8 4 V20", "M16 4 V20", "M4 8 H8", "M4 12 H8", "M4 16 H8", "M16 8 H20", "M16 12 H20", "M16 16 H20",
    )
    val Series = lineIcon(
        "series",
        "M5 9 H19 a1 1 0 0 1 1 1 V19 a1 1 0 0 1 -1 1 H5 a1 1 0 0 1 -1 -1 V10 a1 1 0 0 1 1 -1 Z",
        "M6.5 6 H17.5", "M8.5 3.5 H15.5",
    )
    val Live = lineIcon(
        "live",
        "M4 7 H20 a1 1 0 0 1 1 1 V17 a1 1 0 0 1 -1 1 H4 a1 1 0 0 1 -1 -1 V8 a1 1 0 0 1 1 -1 Z",
        "M8.5 21 H15.5", "M9 3 L12 6 L15 3",
    )
    val Search = lineIcon(
        "search",
        "M10.5 4 a6.5 6.5 0 1 1 0 13 a6.5 6.5 0 1 1 0 -13 Z",
        "M15.3 15.3 L20 20",
    )
    val Settings = lineIcon(
        "settings",
        // Ingranaggio (gearshape): otto denti e il foro centrale.
        "M18.51 9.42 L21.01 10.13 L21.01 13.87 L18.51 14.58 L18.42 14.78 L19.69 17.05 L17.05 19.69 L14.78 18.42 L14.58 18.51 L13.87 21.01 L10.13 21.01 L9.42 18.51 L9.22 18.42 L6.95 19.69 L4.31 17.05 L5.58 14.78 L5.49 14.58 L2.99 13.87 L2.99 10.13 L5.49 9.42 L5.58 9.22 L4.31 6.95 L6.95 4.31 L9.22 5.58 L9.42 5.49 L10.13 2.99 L13.87 2.99 L14.58 5.49 L14.78 5.58 L17.05 4.31 L19.69 6.95 L18.42 9.22 Z",
        "M12 9 a3 3 0 1 1 0 6 a3 3 0 1 1 0 -6 Z",
    )

    private fun lineIcon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .apply {
                paths.forEach { d ->
                    addPath(
                        pathData = PathParser().parsePathString(d).toNodes(),
                        stroke = SolidColor(Color.Black),
                        strokeLineWidth = 1.8f,
                        strokeLineCap = StrokeCap.Round,
                        strokeLineJoin = StrokeJoin.Round,
                    )
                }
            }
            .build()
}
