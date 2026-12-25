package app.chirl.look

import androidx.compose.ui.graphics.Color

/** Colours that mean the same on every call, whatever the theme or the wallpaper. */
internal object CallColors {
    /** Decline, cancel and end. Nothing else in Chirl is this red. */
    val End = Color(0xFFE4252B)
    val OnEnd = Color.White

    /** Behind a video, and the buttons on it. The room is dark in both themes. */
    val Night = Color(0xFF101311)
    val NightCard = Color(0xFF1B201D)
    val NightButton = Color(0xFF2B312E)
    val NightSoft = Color(0xFFC3C9C5)
}
