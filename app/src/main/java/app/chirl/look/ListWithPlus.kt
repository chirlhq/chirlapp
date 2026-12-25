package app.chirl.look

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Where the yellow button stands, so that a notice can stand beside it. */
internal object PlusPlace {
    val Bottom: Dp = 20.dp
    /** The button and the gap before it. */
    val Beside: Dp = 74.dp
}

/** A page with the one thing it makes in the corner. [list] must use the padding, so its last row is never covered. */
@Composable
internal fun ListWithPlus(label: String, make: () -> Unit, modifier: Modifier = Modifier, list: @Composable BoxScope.(PaddingValues) -> Unit) {
    val page = MaterialTheme.colorScheme.background
    Box(modifier.fillMaxSize()) {
        list(PaddingValues(bottom = 116.dp))
        // The list fades out behind the button. Taps still reach it.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(112.dp)
                .background(Brush.verticalGradient(0f to page.copy(alpha = 0f), .24f to page))
        )
        PlusButton(label, Modifier.align(Alignment.BottomEnd).padding(bottom = PlusPlace.Bottom), tap = make)
    }
}
