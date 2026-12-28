package io.github.muhammadhanzala103.sadaa.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The icons of the app, drawn as lines of the same weight. */
object Icons {
    private fun lines(name: String, vararg paths: String) = lazy { build(name, paths, filled = false) }
    private fun filled(name: String, vararg paths: String) = lazy { build(name, paths, filled = true) }

    private fun build(name: String, paths: Array<out String>, filled: Boolean): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(
                    pathData = PathParser().parsePathString(it).toNodes(),
                    fill = if (filled) SolidColor(Color.Black) else null,
                    stroke = if (filled) null else SolidColor(Color.Black),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private fun circle(x: Float, y: Float, r: Float) = "M${x - r},${y}a$r,$r 0 1 0 ${2 * r},0a$r,$r 0 1 0 ${-2 * r},0"

    val Mic by lines("mic", "M12,3a3,3 0 0 1 3,3v5a3,3 0 0 1 -6,0v-5a3,3 0 0 1 3,-3z", "M5,11a7,7 0 0 0 14,0", "M12,18v3")
    val List by lines("list", "M4,6h16", "M4,12h16", "M4,18h10")
    val Sliders by lines("sliders", "M4,7h7", "M15,7h5", "M4,17h3", "M11,17h9", circle(13f, 7f, 2f), circle(9f, 17f, 2f))
    val Settings by lines("settings", circle(12f, 12f, 3f), "M12,3v3", "M12,18v3", "M3,12h3", "M18,12h3", "M5.6,5.6l2.1,2.1", "M16.3,16.3l2.1,2.1", "M5.6,18.4l2.1,-2.1", "M16.3,7.7l2.1,-2.1")
    val Play by filled("play", "M8,5.5v13a1,1 0 0 0 1.5,0.86l10.5,-6.5a1,1 0 0 0 0,-1.72l-10.5,-6.5a1,1 0 0 0 -1.5,0.86z")
    val Pause by filled("pause", "M7,5h2.5a1,1 0 0 1 1,1v12a1,1 0 0 1 -1,1h-2.5a1,1 0 0 1 -1,-1v-12a1,1 0 0 1 1,-1z", "M14.5,5h2.5a1,1 0 0 1 1,1v12a1,1 0 0 1 -1,1h-2.5a1,1 0 0 1 -1,-1v-12a1,1 0 0 1 1,-1z")
    val Flag by lines("flag", "M6,21v-17", "M6,4h11l-2.5,4l2.5,4h-11")
    val Share by lines("share", circle(18f, 5f, 2.5f), circle(6f, 12f, 2.5f), circle(18f, 19f, 2.5f), "M8.3,10.8l7.4,-4.5", "M8.3,13.2l7.4,4.5")
    val Trash by lines("trash", "M4,7h16", "M9,7v-3h6v3", "M6,7l1,13h10l1,-13", "M10,11v5", "M14,11v5")
    val Restore by lines("restore", "M4,12a8,8 0 1 0 2.5,-5.8l-2.5,2.3", "M4,4v4.5h4.5")
    val Scissors by lines("scissors", circle(6f, 6f, 2.5f), circle(6f, 18f, 2.5f), "M8.2,7.5l11.8,8.5", "M8.2,16.5l11.8,-8.5")
    val Search by lines("search", circle(11f, 11f, 6.5f), "M16,16l4.5,4.5")
    val Folder by lines("folder", "M3,6.5a1.5,1.5 0 0 1 1.5,-1.5h4.5l2,2.5h8.5a1.5,1.5 0 0 1 1.5,1.5v9a1.5,1.5 0 0 1 -1.5,1.5h-15a1.5,1.5 0 0 1 -1.5,-1.5z")
    val Info by lines("info", circle(12f, 12f, 9f), "M12,11v5.5", "M12,7.5v0.01")
    val Right by lines("right", "M9,5l7,7l-7,7")
    val Down by lines("down", "M5,9l7,7l7,-7")
    val Up by lines("up", "M5,15l7,-7l7,7")
    val Back by lines("back", "M20,12h-16", "M10,6l-6,6l6,6")
    val Close by lines("close", "M6,6l12,12", "M18,6l-12,12")
    val Check by lines("check", "M5,12.5l4.5,4.5l9.5,-10")
    val Plus by lines("plus", "M12,5v14", "M5,12h14")
    val Star by lines("star", STAR)
    val StarFilled by filled("starFilled", STAR)
    val Sun by lines("sun", circle(12f, 12f, 4f), "M12,2.5v2", "M12,19.5v2", "M2.5,12h2", "M19.5,12h2", "M5.3,5.3l1.4,1.4", "M17.3,17.3l1.4,1.4", "M5.3,18.7l1.4,-1.4", "M17.3,6.7l1.4,-1.4")
    val Moon by lines("moon", "M20,14.5a8.5,8.5 0 1 1 -10.5,-10.5a7,7 0 0 0 10.5,10.5z")
    val Globe by lines("globe", circle(12f, 12f, 9f), "M3,12h18", "M12,3c3,3 4,6 4,9s-1,6 -4,9c-3,-3 -4,-6 -4,-9s1,-6 4,-9")
    val Wand by lines("wand", "M4,20l11,-11", "M17,3v4", "M15,5h4", "M20,11v3", "M18.5,12.5h3", "M8,3v3", "M6.5,4.5h3")
    val Message by lines("message", "M4,5h16v11h-9l-5,4v-4h-2z", "M8,9h8", "M8,12h5")
    val Lecture by lines("lecture", "M4,4h16v10h-16z", "M12,14v3", "M8,21l4,-4l4,4", "M8,8h8", "M8,11h4")
    val Music by lines("music", circle(7f, 17.5f, 2.5f), circle(17f, 15.5f, 2.5f), "M9.5,17.5v-12l10,-2v12")
    val Compress by lines("compress", "M12,3v6", "M9,6.5l3,3l3,-3", "M12,21v-6", "M9,17.5l3,-3l3,3", "M4,12h16")
    val Download by lines("download", "M12,4v11", "M7,10.5l5,5l5,-5", "M5,20h14")
    val Upload by lines("upload", "M12,15v-11", "M7,8.5l5,-5l5,5", "M5,20h14")
    val Pencil by lines("pencil", "M4,20l1,-4.5l11,-11l3.5,3.5l-11,11z", "M14,6.5l3.5,3.5")
    val Join by lines("join", "M3,8h7v8h-7z", "M14,8h7v8h-7z", "M10,12h4")
    val Fade by lines("fade", "M3,19l6,-13h6l6,13")
    val Volume by lines("volume", "M4,9.5h3.5l4.5,-4v13l-4.5,-4h-3.5z", "M15.5,9a4,4 0 0 1 0,6", "M18,6.5a7.5,7.5 0 0 1 0,11")
    val Replay by lines("replay", "M4,12a8,8 0 1 0 2.5,-5.8l-2.5,2.3", "M4,4v4.5h4.5", "M10,10l1.5,-1v6.5")
    val Forward by lines("forward", "M20,12a8,8 0 1 1 -2.5,-5.8l2.5,2.3", "M20,4v4.5h-4.5", "M11,10l1.5,-1v6.5")
}

private const val STAR = "M12,3.5l2.6,5.4l5.9,0.8l-4.3,4.1l1,5.9l-5.2,-2.8l-5.2,2.8l1,-5.9l-4.3,-4.1l5.9,-0.8z"
