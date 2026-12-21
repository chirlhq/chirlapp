package app.chirl

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import app.chirl.model.Places
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull

/**
 * A list that opens where the person left it, after another tab, another screen or Android closing
 * Chirl in the background. Each [key] keeps its own place. Until [ready], the rows the place points
 * at are not there yet, so the list waits and then goes to it.
 */
@Composable
fun rememberKeptList(places: Places, key: String, ready: Boolean): LazyListState {
    val saved = remember(key) { places.scroll(key) }
    val list =
        remember(key) { if (ready && saved != null) LazyListState(saved[0], saved[1]) else LazyListState() }
    var placed by remember(key) { mutableStateOf(ready || saved == null) }
    LaunchedEffect(key, ready) {
        if (ready && !placed) {
            saved?.let { list.scrollToItem(it[0], it[1]) }
            placed = true
        }
    }
    LaunchedEffect(list, key) {
        snapshotFlow { if (placed) list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset else null }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { (index, offset) -> places.scroll(key, index, offset) }
    }
    return list
}
