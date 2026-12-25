package app.chirl.look

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Chirl's own icons: one line of one width with round ends, on a 24 by 24 grid. Every screen uses
 * these, so that all of them look drawn by the same hand.
 */
internal object Glyph {
    private fun solid(path: String) = line(path, filled = true)

    private fun line(path: String, width: Float = 1.9f, turns: Boolean = false, filled: Boolean = false) =
        lazy(LazyThreadSafetyMode.NONE) {
            ImageVector.Builder("glyph", 24.dp, 24.dp, 24f, 24f, autoMirror = turns)
                .addPath(
                    addPathNodes(path),
                    PathFillType.NonZero,
                    fill = if (filled) SolidColor(Color.Black) else null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
                .build()
        }

    val Phone by line("M6 3.5h3l1.6 4.2-2 1.6a12 12 0 0 0 6.1 6.1l1.6-2 4.2 1.6v3a2 2 0 0 1-2.2 2A17 17 0 0 1 4 5.7a2 2 0 0 1 2-2.2Z")
    val Message by line("M4 5h16v12H8.5L4 20.5Z")
    val Video by line("M3.5 6.5h11v11h-11ZM14.5 10.5l6-3.5v10l-6-3.5")
    val Bell by line("M6 17V11a6 6 0 0 1 12 0v6l1.5 1.5h-15ZM10 21h4")
    val Sliders by line("M4 7h9M17 7h3M4 17h3M11 17h9M15 4.8v4.4M9 14.8v4.4")
    val Search by line("M10.5 4a6.5 6.5 0 1 1 0 13a6.5 6.5 0 0 1 0-13ZM15.5 15.5 20.5 20.5")
    val Recent by line("M12 4a8 8 0 1 1-7.7 5.8M4 5v5h5M12 8v4.5l3 2")
    val People by line("M9 5a3.2 3.2 0 1 1 0 6.4A3.2 3.2 0 0 1 9 5ZM3 19.5c0-3.3 2.5-5.3 6-5.3s6 2 6 5.3M16 5.4a3 3 0 0 1 0 5.7M17.5 14.6c2.2.6 3.5 2.3 3.5 4.9")
    val Back by line("M20 12H5M11 6l-6 6 6 6", turns = true)
    val Close by line("M6 6l12 12M18 6 6 18")
    val Plus by line("M12 5v14M5 12h14")
    val Dial by line("M6 5h.01M12 5h.01M18 5h.01M6 11h.01M12 11h.01M18 11h.01M6 17h.01M12 17h.01M18 17h.01", 3.2f)
    val MicOff by line("M12 3.5a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0v-5a3 3 0 0 1 3-3ZM5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v3M4 4l16 16")
    val Speaker by line("M4 9.5h3.5L12 5.5v13L7.5 14.5H4ZM15.5 9a4.5 4.5 0 0 1 0 6M18 6.5a8 8 0 0 1 0 11")
    val Pause by line("M9 5.5v13M15 5.5v13")
    val Note by line("M6 3.5h8.5L19 8v12.5H6ZM9.5 12h6M9.5 16h4")
    val Star by line("M12 4l2.4 5.2 5.6.6-4.2 3.8 1.2 5.6-5-2.9-5 2.9 1.2-5.6L4 9.8l5.6-.6Z")
    val Check by line("M5 12.5l4.5 4.5L19 7.5")
    val Right by line("M9.5 6l6 6-6 6", turns = true)
    val Down by line("M6 9.5l6 6 6-6")
    val Send by line("M5 12h13M12.5 6l6 6-6 6", turns = true)
    val Image by line("M4 5h16v14H4ZM4 16l5-5 4 4 2.5-2.5L20 17M15 9h.01")
    val Copy by line("M8.5 8.5h11v11h-11ZM15.5 8.5v-4h-11v11h4")
    val Lock by line("M7 11V8a5 5 0 0 1 10 0v3M6 11h12a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-8a1 1 0 0 1 1-1z")
    val Shield by line("M12 3.5l7 2.5v5.5c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9V6Z")
    val HangUp by line("M3 14.5c0-6.5 18-6.5 18 0l-1 1.5-4.5-1.2v-2.6a13 13 0 0 0-7 0v2.6L4 16Z")
    val Missed by line("M4 7l8 8 8-8M4 13V7h6")
    val Out by line("M7 17 17 7M9 7h8v8")
    val In by line("M17 7 7 17M7 9v8h8")
    val Palette by line("M12 4a8 8 0 1 0 0 16c1.5 0 2-1 1.5-2.2-.6-1.5.3-2.8 2-2.8H18c1.3 0 2-1.2 2-3A8 8 0 0 0 12 4ZM8 11h.01M11 8h.01M15 8.5h.01")
    val Clock by line("M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16ZM12 8v4.5l3 2")
    val Box by line("M4 8l8-4 8 4v8.5l-8 4-8-4ZM4 8l8 4 8-4M12 12v8.5")
    val Train by line("M6 4h12v12H6ZM6 11h12M8 20l2-4M16 20l-2-4M9 13.5h.01M15 13.5h.01")
    val Card by line("M3.5 6h17v12h-17ZM3.5 10h17")
    val Save by line("M12 4v10M7.5 10l4.5 4.5 4.5-4.5M5 19.5h14")
    val Bin by line("M5 7h14M9.5 7V4.5h5V7M7 7l1 13h8l1-13")
    val Key by line("M8 11a4 4 0 1 1 0 8 4 4 0 0 1 0-8ZM11 12l8-8M16 7l3 3")
    val Bank by line("M4 9.5l8-5 8 5ZM6 10v7M10 10v7M14 10v7M18 10v7M4 19.5h16")
    val Eye by line("M3 12c4-7.5 14-7.5 18 0-4 7.5-14 7.5-18 0ZM12 9.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5Z")
    val Warn by line("M12 4l9 15.5H3ZM12 10v4.5M12 17h.01")
    val Tag by line("M4 4h8l8 8-8 8-8-8ZM8 8h.01")
    val Share by line("M12 15V4M8 7.5 12 3.5l4 4M5 12v8h14v-8")
    val Erase by line("M9 6h11.5v12H9L3.5 12ZM12 9.5l5 5M17 9.5l-5 5", turns = true)
    val BellOff by line("M6 17V11a6 6 0 0 1 12 0v6l1.5 1.5h-15ZM10 21h4M4 4l16 16")
    val Mic by line("M12 3.5a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0v-5a3 3 0 0 1 3-3ZM5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v3")
    val Person by line("M12 4.4a3.6 3.6 0 1 1 0 7.2A3.6 3.6 0 0 1 12 4.4ZM5 20c.5-4 3-6 7-6s6.5 2 7 6")
    val AddPerson by line("M9 5a3.2 3.2 0 1 1 0 6.4A3.2 3.2 0 0 1 9 5ZM3 19.5c0-3.3 2.5-5.3 6-5.3s6 2 6 5.3M18.5 7v6M15.5 10h6")
    val Edit by line("M4 20l1-4.5L16 4.5l3.5 3.5L8.5 19ZM13.5 7l3.5 3.5")
    val Record by line("M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16ZM12 10a2 2 0 1 1 0 4 2 2 0 0 1 0-4ZM12 11.5v1")
    val Block by line("M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16ZM6.4 6.4l11.2 11.2")
    val More by line("M12 5.5h.01M12 12h.01M12 18.5h.01", 3.8f)
    val Sort by line("M4 7h6l2 2h8v10H4ZM9 14h6M12.5 11.5 15 14l-2.5 2.5")
    val Film by line("M4 5h16v14H4ZM8 5v14M16 5v14M4 12h16")
    val Heart by line("M12 20C2 13 4 5 9 5c1.5 0 3 1 3 2.5C12 6 13.5 5 15 5c5 0 7 8-3 15Z")
    val Merge by line("M12 20v-7M12 13 6 6M12 13l6-7M6 10V6h4M14 6h4v4")
    val Forward by line("M13 6l6 6-6 6M19 12H9a5 5 0 0 0-5 5v2", turns = true)
    val Open by line("M10 5H5v14h14v-5M14 4.5h5.5V10M19.5 4.5 11 13")
    val Receipt by line("M6 3.5h12v17l-3-2-3 2-3-2-3 2ZM9.5 8.5h5M9.5 12.5h5")
    val Shop by line("M4 9.5 6 4.5h12l2 5M4 9.5h16M5.5 9.5v10h13v-10M10 19.5v-5h4v5")
    val Cake by line("M4.5 12h15v7.5h-15ZM4.5 15.5c2.5 2 5-1 7.5 0s5 2 7.5 0M12 12V8.5M12 5.5v-1")
    val Mail by line("M3.5 6h17v12h-17ZM4 6.5l8 6.5 8-6.5")
    val Wallet by line("M4 7h14v-2.5H6a2 2 0 0 0-2 2V17a2 2 0 0 0 2 2h14V7h-2M16 13h.01")
    val Attach by line("M19 11.5l-7.5 7.5a4.6 4.6 0 0 1-6.5-6.5L13 4.5a3 3 0 0 1 4.3 4.3l-7.8 7.7a1.5 1.5 0 0 1-2.1-2.1l7-7")
    val Motion by line("M10.5 6a6 6 0 1 1 0 12 6 6 0 0 1 0-12ZM17 6.5c2.5 3 2.5 8 0 11M20 4.5c2 4.5 2 10.5 0 15")
    val Archive by line("M3.5 5h17v4h-17ZM5 9v10.5h14V9M10 13h4")
    val Bluetooth by line("M7 8l10 8-5 4.5v-17L17 8 7 16")
    val Flip by line("M4 7h4l1.5-2h5L16 7h4v12H4ZM9 13a3 3 0 0 1 5.5-1.5M15 13a3 3 0 0 1-5.5 1.5")
    val Done by line("M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16ZM8.5 12.5l2.5 2.5 4.5-5")
    val Ring by line("M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16Z")
    val List by line("M4 7l1.5 1.5L8 6M4 16l1.5 1.5L8 15M11.5 7.5H20M11.5 16.5H20")
    val Moon by line("M19.5 14.5A8 8 0 0 1 9.5 4.5a8 8 0 1 0 10 10Z")
    val Bus by line("M5 5h14v12H5ZM5 11.5h14M7.5 17v2.5M16.5 17v2.5M8.5 14.3h.01M15.5 14.3h.01")
    val Smile by line("M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16ZM9 10h.01M15 10h.01M8.5 14c1.5 2.3 5.5 2.3 7 0")
    val Calendar by line("M4.5 6h15v13.5h-15ZM4.5 10.5h15M8.5 3.5V7M15.5 3.5V7")
    val Repeat by line("M4.5 11a7.5 7.5 0 0 1 13-4.5L20 9M20 4.5V9h-4.5M19.5 13a7.5 7.5 0 0 1-13 4.5L4 15M4 19.5V15h4.5")
    val File by line("M6 3.5h8.5L19 8v12.5H6ZM14 3.5V8.5h5")
    val Plane by line("M20.5 4 3.5 10.5l6 3 3 6.5ZM9.5 13.5 20.5 4")
    val Chats by line("M3.5 4.5h12v9H7L3.5 16.5ZM18.5 8h2v12l-3.5-3H9.5")
    val Wide by line("M4.5 9V4.5H9M15 4.5h4.5V9M19.5 15v4.5H15M9 19.5H4.5V15")
    val Read by line("M20 9.5V17H8.5L4 20.5V5h10M16.5 5.5l1.7 1.7L21.5 4")
    val Tune by line("M9 18V6l10-2v12M6.5 15.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5ZM16.5 13.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5Z")
    val AddBell by line("M13 5a6 6 0 0 0-7 6v6l-1.5 1.5h15L18 17v-4M10 21h4M18 4v6M15 7h6")
    val PersonOff by line("M12 4.4a3.6 3.6 0 1 1 0 7.2A3.6 3.6 0 0 1 12 4.4ZM5 20c.5-4 3-6 7-6s6.5 2 7 6M4 4l16 16")
    val PhoneOff by line("M6 3.5h3l1.6 4.2-2 1.6a12 12 0 0 0 6.1 6.1l1.6-2 4.2 1.6v3a2 2 0 0 1-2.2 2A17 17 0 0 1 4 5.7a2 2 0 0 1 2-2.2ZM20 4 4 20")
    val Place by line("M12 21c-5-5-7-8-7-11a7 7 0 0 1 14 0c0 3-2 6-7 11ZM12 7.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5Z")
    val Play by line("M7.5 4.5 19 12 7.5 19.5Z")
    val Pin by line("M9 4h6l-1 6 3.5 3.5h-11L10 10ZM12 13.5V20.5")
    val Restore by line("M4 12a8 8 0 1 0 2.5-5.8L4 8.5M4 4v4.5h4.5M12 8.5V13l3 1.5")
    val Unbin by line("M5 7h14M9.5 7V4.5h5V7M7 7l1 13h8l1-13M12 16.5V11M9.8 13 12 10.8l2.2 2.2")
    val BinOff by line("M5 7h14M9.5 7V4.5h5V7M7 7l1 13h8l1-13M10 11.5l4 4M14 11.5l-4 4")
    val Sim by line("M7 3.5h7.5L18.5 8v12.5H7ZM10 12h5v5h-5Z")
    val Handset by line("M7 3h10v18H7ZM11 17.5h2")
    val Swap by line("M4 8.5h15M15.5 5 19 8.5 15.5 12M20 15.5H5M8.5 12 5 15.5 8.5 19")
    val Letters by line("M4 7V5h10v2M9 5v14M7 19h4M13.5 13v-1.5h7V13M17 11.5V19M15.5 19h3")
    val Buzz by line("M8 4.5h8v15H8ZM5 9v6M19 9v6M2.5 10.5v3M21.5 10.5v3")
    val VideoOff by line("M3.5 6.5h11v11h-11ZM14.5 10.5l6-3.5v10l-6-3.5M4 3.5 20 20.5")
    val EyeOff by line("M3 12c4-7.5 14-7.5 18 0-4 7.5-14 7.5-18 0ZM12 9.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5ZM4 4l16 16")
    val Voicemail by line("M7 8.5a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7ZM17 8.5a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7ZM7 15.5h10")
    val Sun by line("M12 8a4 4 0 1 1 0 8 4 4 0 0 1 0-8ZM12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M18.7 5.3l-1.4 1.4M6.7 17.3l-1.4 1.4")
    val Dusk by line("M3 18.5h18M7 15a5 5 0 0 1 10 0M12 4v3M4.5 8.5l1.7 1.7M19.5 8.5l-1.7 1.7")
    val Tiles by line("M4 4h7v7H4ZM13.5 4h6.5v7h-6.5ZM4 13.5h7V20H4ZM16.7 13.5v6.5M13.5 16.7H20")
    val Minus by line("M5 12h14")
    val Keys by line("M3 6.5h18v11H3ZM6.5 10h.01M10 10h.01M13.500 10h.01M17 10h.01M8 14h8")
    val Unarchive by line("M3.5 5h17v4h-17ZM5 9v10.500h14V9M12 17v-5.500M9.700 13.800 12 11.500l2.300 2.300")
    val Narrow by line("M9 4.500V9H4.500M19.500 9H15V4.500M15 19.500V15h4.500M4.500 15H9v4.500")
    /** The star of a favourite. */
    val StarOn by solid("M12 4l2.4 5.2 5.6.6-4.2 3.8 1.2 5.6-5-2.9-5 2.9 1.2-5.6L4 9.8l5.6-.6Z")
}
