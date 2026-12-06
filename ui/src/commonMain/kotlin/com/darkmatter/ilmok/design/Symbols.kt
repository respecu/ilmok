package com.darkmatter.ilmok.design

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

internal enum class Symbol(private val outline: String) {
    Inbox("M4 6h16l2 9v4H2v-4z M2 15h6l2 3h4l2-3h6"),
    Reports("M6 3h9l4 4v14H6z M14 3v5h5 M9 12h7 M9 16h5"),
    Settings("M4 7h8 M17 7h3 M4 17h3 M12 17h8 M12 4v6h4V4z M8 14v6h4v-6z"),
    Bookmark("M6 4h12v17l-6-4-6 4z"),
    Search("M16 10a6 6 0 1 1-12 0a6 6 0 1 1 12 0 M15 15l5 5"),
    Sync("M19.5 10a7.5 7.5 0 0 0-13-3l-2 2 M4 4v5h5 M4.5 14a7.5 7.5 0 0 0 13 3l2-2 M20 20v-5h-5"),
    Projects("M3 7h7l2 2h9v11H3z M3 7V5h8l2 2"),
    Calendar("M4 6h16v15H4z M8 3v5 M16 3v5 M4 11h16"),
    Clock("M21 12a9 9 0 1 1-18 0a9 9 0 1 1 18 0 M12 7v6l4 2"),
    Check("M4 12l5 5L20 6"), Plus("M12 5v14 M5 12h14"), Close("M6 6l12 12 M18 6L6 18"),
    Menu("M3 6h18 M3 12h18 M3 18h18"), Back("M14 5l-7 7 7 7"),
    External("M13 4h7v7 M20 4l-10 10 M10 6H4v14h14v-6"),
    List("M9 6h12 M9 12h12 M9 18h12 M3 6h1 M3 12h1 M3 18h1"),
    Note("M5 3h14v18H5z M8 8h8 M8 12h8 M8 16h5"),
    Spark("M12 2l2.2 6.8L21 11l-6.8 2.2L12 20l-2.2-6.8L3 11l6.8-2.2z M20 16v5 M17.5 18.5h5"),
    Link("M10 7l2-2a5 5 0 0 1 7 7l-2 2 M14 17l-2 2a5 5 0 0 1-7-7l2-2 M8 16l8-8"),
    Alert("M12 3l10 17H2z M12 9v5 M12 17v.5");

    val image by lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(PathParser().parsePathString(outline).toNodes(), stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.65f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        }.build()
    }
}

@Composable
internal fun Glyph(symbol: Symbol, modifier: Modifier = Modifier.size(Layout.icon), tint: Color = LocalContentColor.current) {
    Icon(symbol.image, contentDescription = null, modifier = modifier, tint = tint)
}

@Composable
internal fun BrandMark() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(Layout.mark).background(colors.primary, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize(.64f)) {
            val u = size.minDimension / 24f
            scale(u, u, Offset.Zero) {
                val leaf = Path().apply { moveTo(2f, 5f); lineTo(12f, 8f); lineTo(22f, 4f); lineTo(22f, 9f); lineTo(12f, 13f); lineTo(2f, 10f); close() }
                drawPath(leaf, colors.onPrimary)
                translate(top = 7f) { drawPath(leaf, colors.onPrimary.copy(alpha = .7f)) }
            }
        }
    }
}

/** The stacked sheets echo the brand mark and keep the header artwork independent of text. */
@Composable
internal fun PaperStack(modifier: Modifier) {
    val a = LocalAccents.current
    Canvas(modifier) {
        val unit = minOf(size.width / 176f, size.height / 108f)
        translate(size.width - 176f * unit, (size.height - 108f * unit) / 2f) {
            scale(unit, unit, Offset.Zero) {
                rotate(-13f, Offset(99f, 56f)) {
                    fun sheet(color: Color, x: Float, y: Float) =
                        drawRoundRect(color, Offset(x, y), Size(94f, 61f), CornerRadius(9f))
                    sheet(a.artBack, 56f, 40f)
                    sheet(a.artMiddle, 49f, 31f)
                    sheet(a.artFace, 42f, 21f)
                    drawRoundRect(a.artInk, Offset(54f, 32f), Size(15f, 15f), CornerRadius(4f))
                    drawLine(a.artFace, Offset(57f, 39f), Offset(60f, 42f), 1.6f)
                    drawLine(a.artFace, Offset(60f, 42f), Offset(66f, 36f), 1.6f)
                    drawRoundRect(a.artInk.copy(alpha = .76f), Offset(76f, 35f), Size(43f, 4f), CornerRadius(2f))
                    drawRoundRect(a.artInk.copy(alpha = .38f), Offset(76f, 43f), Size(28f, 3f), CornerRadius(2f))
                    drawRoundRect(a.artMiddle, Offset(54f, 58f), Size(65f, 4f), CornerRadius(2f))
                    drawRoundRect(a.artMiddle, Offset(54f, 67f), Size(45f, 3f), CornerRadius(2f))
                }
            }
        }
    }
}
