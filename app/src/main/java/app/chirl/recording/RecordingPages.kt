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
import android.media.PlaybackParams
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import app.chirl.*
import app.chirl.chat.owner
import app.chirl.model.AppGraph
import app.chirl.phone.callTime
import app.chirl.smart.Speed
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal val AppState.recorded
    get() = (recordings as? Content.Ready)?.value.orEmpty()

internal fun spoken(ms: Long): String {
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
    PageHead(detail = "Locked on this phone")
    val months = remember(state.recorded) { state.recorded.sortedByDescending { it.at }.groupBy { YearMonth.from(dayOf(it.at)) } }
    val records = remember { CallRecorder.supported(context) }
    ListWithPlus("Add recording", { if (!busy) picker.launch(arrayOf("audio/*")) }, Modifier.padding(horizontal = 16.dp)) { space ->
        Column(Modifier.fillMaxSize()) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            if (failed)
                Text(
                    "Couldn’t add this file. It may not be audio, or your storage is full.",
                    Modifier.padding(vertical = 8.dp),
                    color = MaterialTheme.colorScheme.error,
                )
            when (state.recordings) {
                Content.Loading -> WaitingRows()
                Content.Retry -> Failed("Couldn’t open your recordings", retry)
                is Content.Ready ->
                    LazyColumn(contentPadding = space) {
                        months.forEach { (month, list) ->
                            item(key = month.toString()) { SectionHead(monthName(month)) }
                            items(list, key = { it.id }) { item ->
                                Wide { row ->
                                    PersonLine(
                                        state.ownerOf(item),
                                        shortDay(dayOf(item.at)) + ", " + localTime(item.at),
                                        modifier = row,
                                        trail = { Lasted(item.length) },
                                        click = { go(Screen(Page.Recording, item.id)) },
                                    )
                                }
                            }
                        }
                        if (!records)
                            item { Footnote("Most phones let only their own phone app record. If yours does, add its files here to keep them with the person.") }
                    }
                else ->
                    QuietPage(
                        Glyph.Record,
                        "No recordings",
                        if (records) "Tap Record during a call, or add an audio file."
                        else "Most phones let only their own phone app record. If yours does, add its files here to keep them with the person.",
                    )
            }
        }
    }
}

private fun monthName(month: YearMonth): String {
    val now = YearMonth.now()
    return if (month == now) "This month" else month.format(DateTimeFormatter.ofPattern(if (month.year == now.year) "MMMM" else "MMMM yyyy"))
}

@Composable
private fun Lasted(ms: Long) =
    Text(
        callTime(ms / 1000),
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

internal class Player(recordings: Recordings, recording: Recording, private val audio: AudioManager) {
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
        pace()
    }

    /** How fast it plays. The voice keeps its pitch. */
    var speed = Speed.Normal
        set(value) {
            field = value
            pace()
        }

    /** Only while it plays, because a new pace would start a player that is paused. */
    private fun pace() {
        // Some phones refuse a pace. Then it goes on as before.
        if (playing) runCatching { player.playbackParams = PlaybackParams().setSpeed(speed.rate).setPitch(1f) }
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
        else QuietPage(Glyph.Record, "Recording not found", "It may have been deleted.")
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
    var speed by rememberSaveable { mutableStateOf(Speed.Normal.name) }
    LaunchedEffect(player, speed) { player?.speed = Speed.of(speed) }
    var deleting by remember { mutableStateOf(false) }
    if (deleting)
        ChirlDialog(
            "Delete this recording?",
            "Delete",
            danger = true,
            cancel = { deleting = false },
            text = {
                Text(
                    "This can’t be undone. What Chirl wrote down from it goes too." +
                        if (recording.added) " The original file stays where it is." else ""
                )
            },
        ) {
            deleting = false
            player?.pause()
            back()
            AppGraph.of(context).background { recordings.delete(recording.id) }
        }
    PageHead(title = "", end = { SpringIconButton({ deleting = true }) { Icon(Glyph.Bin, "Delete recording") } })
    val sums = recording.text != null || remember { Speech.available(context) }
    FootPage({
        if (sums)
            BigButton(
                "Sum it up",
                color = MaterialTheme.colorScheme.surfaceContainer,
                ink = MaterialTheme.colorScheme.onSurface,
                icon = Glyph.List,
                height = 64.dp,
            ) {
                player?.pause()
                go(Screen(Page.Summary, "rec:" + recording.id))
            }
    }) {
        val sound = player
        Wide { row ->
            ChirlRow(
                AnnotatedString(person.name),
                row,
                below = {
                    Text(
                        shortDay(dayOf(recording.at)) + ", " + localTime(recording.at),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                lead = { Face(person, 72.dp) },
                large = true,
            ) {
                go(Screen(if (person.id.isEmpty()) Page.Unknown else Page.Timeline, person.id.ifEmpty { recording.number }))
            }
        }
        when {
            opening -> Loading()
            sound == null || sound.failed -> StateHead("This recording can’t be played", "Its file is missing or damaged.", icon = Glyph.Warn)
            else -> {
                val length = recording.length.coerceAtLeast(1)
                Spacer(Modifier.height(16.dp))
                SoundWave(recording.peaks, (sound.position.toFloat() / length).coerceIn(0f, 1f), callTime(sound.position / 1000)) { sound.seek((it * length).toLong()) }
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.SpaceBetween) {
                    Text(callTime(sound.position / 1000), style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"))
                    Lasted(recording.length)
                }
                val now = Speed.of(speed)
                PlayKeys(
                    sound.playing,
                    now.label,
                    "Speed, " + now.says.lowercase(),
                    back = { sound.seek((sound.position - 10_000).coerceAtLeast(0)) },
                    play = { if (sound.playing) sound.pause() else sound.play() },
                    faster = { speed = now.next().name },
                )
                if (sound.busy) Footnote("Another sound is playing. Try again after the call.")
                // A file from another app does not say when its sound began.
                val said =
                    remember(state.notes, recording, person.id) {
                        if (recording.added || person.id.isEmpty()) emptyList()
                        else
                            (state.notes as? Content.Ready)?.value.orEmpty()
                                .filter { it.personId == person.id && it.timestamp - recording.at in 0..recording.length }
                                .sortedBy { it.timestamp }
                    }
                if (said.isNotEmpty()) {
                    Spacer(Modifier.height(20.dp))
                    SectionHead("Notes from this call")
                    said.forEach { note ->
                        val at = note.timestamp - recording.at
                        MomentLine(callTime(at / 1000), note.text) { sound.seek(at) }
                    }
                }
            }
        }
    }
}

/** Takes the place of the call buttons until the person decides. */
@Composable
internal fun Consent(close: () -> Unit, start: () -> Unit) {
    val ask = rememberPermission(Manifest.permission.RECORD_AUDIO)
    Surface(
        Modifier.fillMaxWidth(),
        shape = Corners.Note,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Text(
            "Get everyone’s consent first. Chirl doesn’t announce the recording, so tell them yourself.",
            Modifier.padding(16.dp),
        )
    }
    Box(Modifier.padding(vertical = 12.dp)) {
        val agreed = {
            ask { allowed ->
                close()
                if (allowed) start() else CallRecorder.notice = "Allow the microphone to record"
            }
        }
        Joined(listOf(Part("Cancel", tap = close), Part("Everyone agreed", Glyph.Check, tap = agreed)), main = 1, height = 56.dp)
    }
}
