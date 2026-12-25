package app.chirl.recording

import app.chirl.look.*
import kotlinx.coroutines.withContext
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.saveable.rememberSaveable
import android.Manifest
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import app.chirl.*
import app.chirl.art.Art
import app.chirl.art.EmptyState
import app.chirl.chat.owner
import app.chirl.model.AppGraph
import app.chirl.phone.callTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal val AppState.recorded
    get() = (recordings as? Content.Ready)?.value.orEmpty()

private fun spoken(ms: Long): String {
    val seconds = ms / 1000
    return if (seconds < 60) "$seconds sec" else "${(seconds + 30) / 60} min"
}

internal fun AppState.ownerOf(recording: Recording): Person =
    owner(recording.number) ?: Person("", recording.number.ifBlank { "Private caller" }, recording.number, hue = 3)

@Composable
internal fun RecordingsScreen(state: AppState, go: (Screen) -> Unit, retry: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
            file = it
            failed = false
        }
    file?.let { source ->
        PersonPicker(state, "Who is in it?", { file = null }) { _, number ->
            file = null
            busy = true
            scope.launch {
                try {
                    val added = AppGraph.of(context).recordings.add(source, number)
                    go(Screen(Page.Recording, added.id))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed = true
                } finally {
                    busy = false
                }
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
    ListWithAction(
        "Add recording",
        Glyph.Plus,
        { if (!busy) picker.launch(arrayOf("audio/*")) },
        true,
    ) { space ->
        Column(Modifier.fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            if (failed)
                Text(
                    "Couldn’t add this file. It may not be audio, or your storage is full.",
                    Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.error,
                )
            when (state.recordings) {
                Content.Loading -> Loading()
                Content.Retry -> Failed("Couldn’t open your recordings", retry)
                is Content.Ready ->
                    LazyColumn(contentPadding = space) {
                        items(state.recorded, key = { it.id }) { item ->
                            val day = dayOf(item.at)
                            PersonLine(
                                state.ownerOf(item),
                                listOf(shortDay(day), localTime(item.at), spoken(item.length))
                                    .joinToString(", "),
                                click = { go(Screen(Page.Recording, item.id)) },
                            )
                        }
                    }
                else ->
                    EmptyState(
                        Art.Reel,
                        "No recordings",
                        if (CallRecorder.supported(context)) "Tap Record during a call, or add an audio file."
                        else
                            "Android lets only the phone app that came with your phone record calls. If yours does, add its files here to keep them with the person.",
                    )
            }
        }
    }
    }
}

private class Player(recordings: Recordings, recording: Recording, private val audio: AudioManager) {
    private val source = recordings.open(recording)
    private val player = MediaPlayer()
    var playing by mutableStateOf(false)
        private set

    var position by mutableLongStateOf(0L)
        private set

    var failed by mutableStateOf(false)
        private set

    private val speech =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    // A call, or another app that plays, pauses this.
    private val focus =
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(speech)
            .setOnAudioFocusChangeListener { if (it < 0) pause() }
            .build()

    init {
        try {
            player.setAudioAttributes(speech)
            player.setDataSource(source)
            player.setOnErrorListener { _, _, _ ->
                failed = true
                playing = false
                true
            }
            player.setOnCompletionListener {
                playing = false
                position = 0
                player.seekTo(0)
                audio.abandonAudioFocusRequest(focus)
            }
            player.prepare()
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    /** Another sound, such as a call, does not give way. */
    var busy by mutableStateOf(false)
        private set

    fun play() {
        busy = audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (busy) return
        player.start()
        playing = true
    }

    fun pause() {
        if (playing) player.pause()
        playing = false
        audio.abandonAudioFocusRequest(focus)
    }

    fun seek(to: Long) {
        position = to
        player.seekTo(to, MediaPlayer.SEEK_CLOSEST)
    }

    fun tick() {
        if (playing) position = player.currentPosition.toLong()
    }

    fun close() {
        playing = false
        player.release()
        source.close()
        audio.abandonAudioFocusRequest(focus)
    }
}

@Composable
internal fun RecordingScreen(
    route: Screen,
    state: AppState,
    go: (Screen) -> Unit,
    back: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recordings = remember { AppGraph.of(context).recordings }
    val recording = state.recorded.find { it.id == route.id }
    if (recording == null) {
        if (state.recordings == Content.Loading) Loading()
        else EmptyState(Art.Reel, "Recording not found", "It may have been deleted.")
        return
    }
    val person = state.ownerOf(recording)
    // Turning the phone carries on from the same moment.
    var at by rememberSaveable(recording.id) { mutableLongStateOf(0L) }
    var opening by remember(recording.id) { mutableStateOf(true) }
    // A long recording takes a moment to open, so the page does not wait for it.
    val player by
        produceState<Player?>(null, recording.id) {
            // Held out here, so a page left while the file opens still closes it.
            var made: Player? = null
            try {
                withContext(Dispatchers.IO) {
                    made =
                        runCatching {
                                Player(recordings, recording, context.getSystemService(AudioManager::class.java))
                            }
                            .getOrNull()
                }
                if (at > 0) made?.seek(at)
                value = made
                opening = false
                awaitCancellation()
            } finally {
                made?.close()
            }
        }
    player?.position?.let { SideEffect { at = it } }
    LifecycleStartEffect(player) { onStopOrDispose { if (player?.playing == true) player?.pause() } }
    LaunchedEffect(player, player?.playing) {
        while (isActive && player?.playing == true) {
            player?.tick()
            delay(100)
        }
    }
    LaunchedEffect(recording.id, player) {
        if (recording.peaks.isEmpty() && player != null)
            try {
                val found = recordings.open(recording).use { peaks(it) }
                recordings.change(recording.id) { it.copy(peaks = found) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // It can still be played without the picture.
            }
    }
    var deleting by remember { mutableStateOf(false) }
    if (deleting)
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete this recording?") },
            text = {
                Text(
                    "This can’t be undone. What Chirl wrote down from it goes too." +
                        if (recording.added) " The original file stays where it is." else ""
                )
            },
            confirmButton = {
                TextButton({
                    deleting = false
                    player?.pause()
                    back()
                    AppGraph.of(context).background { recordings.delete(recording.id) }
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
        )
    PageColumn {
        val player = player
        if (opening) Loading()
        else if (player == null || player.failed)
            EmptyState(
                Art.Reel,
                "This recording can’t be played",
                "Its file is missing or damaged.",
            )
        else
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Wave(recording, player.position, player::seek)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            person.name,
                            Modifier.weight(1f),
                            maxLines = 1,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            callTime(player.position / 1000) + " of " + callTime(recording.length / 1000),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (player.busy)
                        Text("Another sound is playing. Try again after the call.", style = MaterialTheme.typography.bodyMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val part =
                            (if (cramped()) Modifier.fillMaxWidth() else Modifier.weight(1f))
                                .heightIn(min = 48.dp)
                        SpringButton(
                            { if (player.playing) player.pause() else player.play() },
                            part,
                            shape =
                                if (recording.text != null || Speech.available(context))
                                    RoundedCornerShape(28.dp, 8.dp, 8.dp, 28.dp)
                                else RoundedCornerShape(28.dp),
                        ) {
                            Icon(
                                if (player.playing) Glyph.Pause else Glyph.Play,
                                null,
                                Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (player.playing) "Pause" else "Play")
                        }
                        if (recording.text != null || Speech.available(context)) Button(
                            {
                                player.pause()
                                go(Screen(Page.Summary, "rec:" + recording.id))
                            },
                            part,
                            shape = RoundedCornerShape(8.dp, 28.dp, 28.dp, 8.dp),
                            colors =
                                ButtonDefaults.buttonColors(
                                    MaterialTheme.colorScheme.surfaceContainerLowest,
                                    MaterialTheme.colorScheme.onSurface,
                                ),
                        ) {
                            Text("Summarise")
                        }
                    }
                }
            }
        Text(
            listOf(shortDay(dayOf(recording.at)), localTime(recording.at), "Encrypted on this device")
                .joinToString(", "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column {
            val call = remember(recording, state.events) { recording.call(state.events) }
            MenuRow(
                Glyph.Person,
                person.name,
                if (call != null) call.label + " " + whenLabel(call.timestamp) else "No matching call in history",
            ) {
                go(Screen(if (person.id.isEmpty()) Page.Unknown else Page.Timeline, person.id.ifEmpty { recording.number }))
            }
            MenuRow(Glyph.Bin, "Delete recording", "") { deleting = true }
        }
    }
}

/** Drawn from the audio itself. Until it is read, only a plain line shows the position. */
@Composable
private fun Wave(recording: Recording, position: Long, seek: (Long) -> Unit) {
    val played = MaterialTheme.colorScheme.primary
    val rest = played.copy(alpha = .32f)
    val at = (position.toFloat() / recording.length).coerceIn(0f, 1f)
    fun jump(x: Float, width: Int) =
        seek((x / width).coerceIn(0f, 1f).times(recording.length).toLong())
    Canvas(
        Modifier.fillMaxWidth()
            .height(64.dp)
            .semantics {
                contentDescription = "Position"
                stateDescription = callTime(position / 1000)
                progressBarRangeInfo = ProgressBarRangeInfo(at, 0f..1f)
                setProgress {
                    seek((it * recording.length).toLong())
                    true
                }
            }
            .pointerInput(recording.id) { detectTapGestures { jump(it.x, size.width) } }
            .pointerInput(recording.id) {
                detectHorizontalDragGestures { change, _ -> jump(change.position.x, size.width) }
            }
    ) {
        val middle = size.height / 2
        val thick = 5.dp.toPx()
        if (recording.peaks.isEmpty()) {
            drawLine(rest, Offset(thick, middle), Offset(size.width - thick, middle), 3.dp.toPx(), StrokeCap.Round)
            if (at > 0)
                drawLine(played, Offset(thick, middle), Offset(maxOf(thick, size.width * at - thick), middle), 3.dp.toPx(), StrokeCap.Round)
            return@Canvas
        }
        val step = size.width / recording.peaks.size
        recording.peaks.forEachIndexed { i, peak ->
            val x = step * (i + .5f)
            val half = (middle - thick) * peak / 100f
            drawLine(
                if ((i + .5f) / recording.peaks.size <= at) played else rest,
                Offset(x, middle - half),
                Offset(x, middle + half),
                thick,
                StrokeCap.Round,
            )
        }
    }
}

/** Takes the place of the call buttons until the person decides. */
@Composable
internal fun Consent(close: () -> Unit, start: () -> Unit) {
    val ask = rememberPermission(Manifest.permission.RECORD_AUDIO)
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Text(
            "Get everyone’s consent first. Chirl doesn’t announce the recording, so tell them yourself.",
            Modifier.padding(16.dp),
        )
    }
    Box(Modifier.padding(vertical = 12.dp)) {
        TwoChoices("Cancel", "Everyone agreed", refuse = close) {
            ask { allowed ->
                close()
                if (allowed) start() else CallRecorder.notice = "Allow the microphone to record"
            }
        }
    }
}
