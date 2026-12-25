package app.chirl

import app.chirl.look.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chirl.art.Art
import app.chirl.art.EmptyState

/*
 * Every list says the same three things the same way: still loading, nothing here (EmptyState with
 * its own art), and could not read, with Retry.
 */

/** Still loading. Centred, with the same room above it in every list. */
@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/** Could not read. [retry] tries again, and [detail] says what else might help. */
@Composable
fun Failed(title: String, retry: () -> Unit, detail: String = "", modifier: Modifier = Modifier) {
    EmptyState(Art.Unplugged, title, detail, modifier) { SpringButton(retry) { Text("Retry") } }
}
