package app.chirl.look

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp

private val Room = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 28.dp)

/** A page whose main action stays at the bottom, near the thumb. The rest scrolls and fades out above it. */
@Composable
internal fun FootPage(foot: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Footed(foot) { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Room), content = content) }

/** The same around a list that can be long. */
@Composable
internal fun FootList(foot: (@Composable ColumnScope.() -> Unit)?, rows: LazyListScope.() -> Unit) =
    Footed(foot) { LazyColumn(Modifier.fillMaxSize(), contentPadding = Room, content = rows) }

@Composable
private fun Footed(foot: (@Composable ColumnScope.() -> Unit)?, body: @Composable () -> Unit) {
    val page = MaterialTheme.colorScheme.background
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            body()
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp)
                    .background(Brush.verticalGradient(listOf(page.copy(alpha = 0f), page)))
            )
        }
        // A notice stands right above this, so the two never cover each other.
        foot?.let { Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp), content = it) }
    }
}
