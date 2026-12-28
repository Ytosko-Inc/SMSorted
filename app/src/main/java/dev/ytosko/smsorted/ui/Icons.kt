package dev.ytosko.smsorted.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** One hand-drawn icon family: same grid, same rounded stroke. */
object Icons {
    private fun line(path: String, mirror: Boolean = false, width: Float = 1.8f): ImageVector =
        ImageVector.Builder("icon", 24.dp, 24.dp, 24f, 24f, autoMirror = mirror)
            .addPath(PathParser().parsePathString(path).toNodes(), stroke = SolidColor(Color.Black), strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            .build()

    val person = line("M12 12a4 4 0 1 0 0-8a4 4 0 0 0 0 8M4.500 20c.8-4 3.800-6 7.500-6s6.700 2 7.500 6")
    val shop = line("M4 9l1-5h14l1 5zM5 9v11h14V9M9.500 20v-6h5v6")
    val all = line("M5 6h14M5 12h14M5 18h14")
    val search = line("M11 17.500a6.500 6.500 0 1 0 0-13a6.500 6.500 0 0 0 0 13M16 16l4.500 4.500")
    val more = line("M12 5v.01M12 12v.01M12 19v.01", width = 3.2f)
    val back = line("M14.500 5l-7 7l7 7", mirror = true)
    val compose = line("M20 11.500a7.500 7.500 0 1 0-4 6.600M5.500 17l-1 3.500l4-1.200M19 16v6M16 19h6")
    val send = line("M5 12h14M13 6l6 6l-6 6", mirror = true)
    val warning = line("M12 4l9 16H3zM12 10v4M12 17v.01")
    val pin = line("M9 4h6l-1 6l3 3H7l3-3zM12 13v7")
    val archive = line("M4 5h16v4H4zM5.500 9v10h13V9M10 13h4")
    val trash = line("M5 7h14M9.500 7V4.500h5V7M7 7l1 13h8l1-13M10.500 11v5M13.500 11v5")
    val label = line("M4 5v7l8.500 8l7-7L12 5zM8 9v.01")
    val copy = line("M9 9h11v11H9zM5 15H4V4h11v1")
    val check = line("M5 12.500l4.500 4.500L19 7.500")
    val close = line("M6 6l12 12M18 6L6 18")
    val plus = line("M12 5v14M5 12h14")
    val block = line("M12 20.500a8.500 8.500 0 1 0 0-17a8.500 8.500 0 0 0 0 17M6 6l12 12")
    val phone = line("M6 4h3.500l1.500 4.500l-2 1.500a11 11 0 0 0 5 5l1.500-2l4.500 1.500V18a2 2 0 0 1-2 2A15 15 0 0 1 4 6a2 2 0 0 1 2-2")
    val move = line("M4 8h13M13 4l4 4l-4 4M20 16H7M11 12l-4 4l4 4")
    val shield = line("M12 3.500l7 2.500v5.500c0 4.500-3 7.500-7 9c-4-1.500-7-4.500-7-9V6zM9 12l2.200 2.200L15.200 10")
    val bell = line("M6 16V11a6 6 0 0 1 12 0v5l1.500 2h-15zM10 20.500h4")
    val clock = line("M12 20.500a8.500 8.500 0 1 0 0-17a8.500 8.500 0 0 0 0 17M12 7.500V12l3 2")
    val gear = line("M12 15a3 3 0 1 0 0-6a3 3 0 0 0 0 6M12 3v3M12 18v3M3 12h3M18 12h3M5.600 5.600l2.200 2.200M16.200 16.200l2.200 2.200M5.600 18.400l2.200-2.200M16.200 7.800l2.200-2.200")
    val forward = line("M13 6l6 6l-6 6M19 12H9a5 5 0 0 0-5 5v1", mirror = true)
    val folder = line("M4 6h6l2 2.500h8V19H4z")
    val picture = line("M4 5h16v14H4zM8.500 10.500v.01M4 16l4.500-4l3.500 3l3.500-3.500L20 16")
    val next = line("M9 5l7 7l-7 7", mirror = true)
}
