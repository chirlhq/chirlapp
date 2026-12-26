package app.chirl.look

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Two faces in the place of one: a group, or two contacts that may be the same person. */
@Composable
internal fun Overlap(size: Dp = 52.dp, first: @Composable (Dp) -> Unit, second: @Composable (Dp) -> Unit) {
    val each = size * .7f
    Box(Modifier.size(size)) {
        first(each)
        Box(Modifier.align(Alignment.BottomEnd)) { second(each) }
    }
}
