@file:Suppress("DEPRECATION")

package app.chirl.phone

import app.chirl.look.*
import android.telephony.PhoneNumberUtils
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.graphics.drawable.Icon
import android.telecom.*
import android.telephony.TelephonyManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import app.chirl.*
import app.chirl.R
import app.chirl.smart.writtenTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val ALERT = 721
private const val CHANNEL = "voice_calls"
private const val ONGOING = "call_active"
/** Silent channels are hidden on the lock screen, so the call moved to a quiet ordinary one. */
private const val OLD_ONGOING = "ongoing_call"
private var lastDial = -2000L

fun accounts(context: Context): List<PhoneAccountHandle> {
    if (
        context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
    )
        return emptyList()
    return try {
        context.getSystemService(TelecomManager::class.java).callCapablePhoneAccounts
    } catch (_: SecurityException) {
        emptyList()
    }
}

/**
 * Starts a call. Without [account] it uses the SIM chosen for this number, then the general choice.
 * [video] is a video call over the mobile network. True once the call is on its way, so a keypad
 * knows that the digits are no longer needed.
 */
fun placeVoiceCall(
    context: Context,
    number: String,
    account: PhoneAccountHandle? = null,
    video: Boolean = false,
): Boolean {
    // Numbers such as 1800-FLOWERS are dialled by the letters on the keys.
    val value = PhoneNumberUtils.convertKeypadLettersToDigits(number.trim())
    val manager = context.getSystemService(TelecomManager::class.java)
    val uri = Uri.fromParts("tel", value, null)
    if (value.isBlank()) return false
    // Nothing below may stand in the way of an emergency call. Android ends other calls for it.
    val emergency = isEmergency(context, value)
    if (!emergency) {
        if (SystemClock.elapsedRealtime() - lastDial < 1200) return false
        // Adding a second call is fine once the first one is connected.
        if (CallRegistry.current.let { it != null && it.state != Call.STATE_ACTIVE && it.state != Call.STATE_HOLDING }) {
            openCall(context)
            return false
        }
    }
    lastDial = SystemClock.elapsedRealtime()
    val ours = manager.defaultDialerPackage == context.packageName
    if (
        ours &&
            context.checkSelfPermission(Manifest.permission.CALL_PHONE) ==
                PackageManager.PERMISSION_GRANTED
    ) {
        try {
            val lines = accounts(context)
            if (!emergency && account != null && account !in lines) {
                Toast.makeText(context, "That line is no longer available", Toast.LENGTH_LONG)
                    .show()
                return false
            }
            val usable = if (video) videoLines(context) else lines
            if (!emergency && video && usable.isEmpty()) {
                Toast.makeText(context, "Your SIM doesn’t offer video calls", Toast.LENGTH_LONG).show()
                return false
            }
            var selected = account
            if (!emergency && account == null) {
                val prefs = CallSettings.of(context)
                val own = prefs.callLines[addressKey(value)].orEmpty()
                when (val use = chooseLine(prefs.callLine, own, usable.map { it.key })) {
                    LineUse.Auto -> if (video) selected = usable.singleOrNull()
                    is LineUse.Line -> selected = usable.first { it.key == use.key }
                    LineUse.Ask,
                    LineUse.Missing -> {
                        lastDial = -2000L
                        DialActivity.choose(context, value, video, use == LineUse.Missing)
                        return false
                    }
                }
            }
            manager.placeCall(
                uri,
                Bundle().apply {
                    if (!emergency && selected != null)
                        putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, selected)
                    if (video && !emergency)
                        putInt(
                            TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE,
                            VideoProfile.STATE_BIDIRECTIONAL,
                        )
                },
            )
            return true
        } catch (_: SecurityException) {
            /* Let the system dialer handle the request. */
        } catch (_: IllegalArgumentException) {
            Toast.makeText(context, "Check this number", Toast.LENGTH_SHORT).show()
            return false
        } catch (_: UnsupportedOperationException) {
            Toast.makeText(context, "Calling is unavailable", Toast.LENGTH_SHORT).show()
            return false
        }
    }
    val candidate =
        manager.defaultDialerPackage?.takeUnless { it == context.packageName }
            ?: manager.systemDialerPackage
    if (candidate == null || candidate == context.packageName) {
        Toast.makeText(context, "Choose a phone app in Settings", Toast.LENGTH_SHORT).show()
        return false
    }
    launchExternal(context, Intent(Intent.ACTION_DIAL, uri).setPackage(candidate))
    return true
}

private fun isEmergency(context: Context, number: String): Boolean =
    try {
        context.getSystemService(TelephonyManager::class.java).isEmergencyNumber(number)
    } catch (_: IllegalStateException) {
        // The phone service is restarting. Android still knows the number when the call is placed.
        PhoneNumberUtils.isEmergencyNumber(number)
    } catch (_: UnsupportedOperationException) {
        false
    }

class ConnectInCallService : InCallService() {
    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallRegistry.service = this
        CallRegistry.attach(call)
        if (call.state != Call.STATE_RINGING) openCall(this)
    }

    override fun onCallRemoved(call: Call) {
        CallRegistry.detach(call)
        super.onCallRemoved(call)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        CallRegistry.audioChanged(audioState)
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        openCall(this)
    }

    override fun onDestroy() {
        if (CallRegistry.service === this) CallRegistry.release()
        super.onDestroy()
    }
}

fun openCall(context: Context) {
    context.startActivity(
        Intent(context, CallActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    )
}

fun openChat(context: Context, number: String) =
    context.startActivity(
        Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
            .setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    )

fun openKeypad(context: Context) =
    context.startActivity(
        Intent(Intent.ACTION_DIAL)
            .setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    )

/** Turns the screen off while the phone is at the ear, so a cheek cannot press anything. */
private class EarSensor(context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val lock =
        if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
            power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "connect:call")
        else null

    fun use(on: Boolean) {
        if (lock == null || lock.isHeld == on) return
        if (on) lock.acquire(4 * 3_600_000L)
        // Waits until the phone leaves the ear before the screen comes back.
        else lock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
    }
}

object CallRegistry {
    private val attached = linkedMapOf<Call, Call.Callback>()
    private var bound = java.lang.ref.WeakReference<InCallService>(null)
    var service: InCallService?
        get() = bound.get()
        set(value) { bound = java.lang.ref.WeakReference(value) }
    var audio by mutableStateOf<CallAudioState?>(null)
    /** Saved contacts for the calls in progress. */
    val people = mutableStateMapOf<Call, app.chirl.Person>()
    /** Calls that can carry video over the mobile network. */
    internal val videos = mutableStateMapOf<Call, VideoLink>()
    /** Callers whose number belongs to nobody saved. It is only known once the contacts were read. */
    internal val strangers = mutableStateMapOf<Call, Unit>()
    /** Why they may be calling, for the alert. */
    private val hints = HashMap<Call, String>()
    private val lookups = HashMap<Call, String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var ear: EarSensor? = null

    /** Digits a number still has to send, such as after "98765;12". The person says when. */
    val waiting = mutableStateMapOf<Call, String>()

    /** Why the last call ended, when Android knows more than that it ended. */
    internal var cause: DisconnectCause? = null

    /** The call screens in sight. A new one can open before the old one is gone. */
    private var screens = 0

    /** The call screen is open and has the same buttons, so its alert stays quiet. */
    val showing
        get() = screens > 0

    internal fun screen(open: Boolean) {
        val before = showing
        screens = (screens + if (open) 1 else -1).coerceAtLeast(0)
        if (showing != before) publish()
    }

    /** The ringing call whose screen was opened because no alert may be shown. */
    private var opened: Call? = null

    private fun identify(call: Call) {
        val context = service?.applicationContext ?: return
        val number = call.number()
        if (number.isBlank() || lookups[call] == number) return
        lookups[call] = number
        people.remove(call)
        strangers.remove(call)
        hints.remove(call)
        scope.launch {
            var stranger = false
            val found =
                try {
                    withContext(Dispatchers.IO) {
                        initRegion(context)
                        val contacts = deviceRepositories(context).contacts
                        contacts.find(number).also {
                            // Two people can share a number. Then nobody is named, but it is no stranger.
                            stranger = it == null && context.grants()[Access.Contacts] == Grant.Ready && !contacts.known(number)
                        }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The number is still shown. The next change to the call tries again.
                    lookups.remove(call, number)
                    null
                }
            fun current() = call in attached && lookups[call] == number
            if (!current()) return@launch
            if (found != null) people[call] = found
            if (stranger) strangers[call] = Unit
            if (found != null || stranger) publish()
            if (call.state != Call.STATE_RINGING) return@launch
            val hint = alertHint(context, call, number, found, stranger) ?: return@launch
            if (current() && call.state == Call.STATE_RINGING) {
                hints[call] = hint
                publish()
            }
        }
    }

    /** One line for the alert over another app. A locked phone shows no history there. */
    private suspend fun alertHint(context: Context, call: Call, number: String, person: app.chirl.Person?, stranger: Boolean): String? {
        if (Build.VERSION.SDK_INT >= 30 && call.details.callerNumberVerificationStatus == Connection.VERIFICATION_STATUS_FAILED)
            return "Careful, it may be a fake"
        if (context.getSystemService(KeyguardManager::class.java).isDeviceLocked) return null
        val story = readStory(context, number, person)
        return lately(story, Clock(System.currentTimeMillis(), java.time.ZoneId.systemDefault()))
            ?: story.found?.takeIf { stranger && story.talk == null }?.let(::writtenTitle)
    }

    /** The call to answer as soon as this one has ended. */
    private var instead: Pair<Call, Call>? = null

    /** Ends one call and takes the other. Android would otherwise only put the first one on hold. */
    fun answerInstead(ending: Call, answering: Call) {
        if (answering.state != Call.STATE_RINGING) return
        instead = ending to answering
        ending.disconnect()
        // A network that is slow to end it must not cost the new call. It then waits on hold.
        tones.postDelayed({ takeOver(ending) }, 3_000)
    }

    private fun takeOver(ending: Call) {
        val (first, next) = instead ?: return
        if (first !== ending) return
        instead = null
        if (next in attached && next.state == Call.STATE_RINGING) next.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    /** The alert's Mute and Speaker buttons say what a tap does, so they follow the route. */
    fun audioChanged(state: CallAudioState) {
        audio = state
        publish()
    }

    fun sense() {
        val context = service ?: return
        val state = current?.state
        val talking =
            state == Call.STATE_ACTIVE || state == Call.STATE_DIALING || state == Call.STATE_CONNECTING
        val route = audio?.route ?: context.callAudioState?.route
        val sensor = ear ?: EarSensor(context.applicationContext).also { ear = it }
        sensor.use(talking && route == CallAudioState.ROUTE_EARPIECE && current?.video != true)
    }
    var revision by mutableIntStateOf(0)

    private fun available(): List<Call> {
        revision
        // Calls inside a group call are part of it, not calls of their own.
        return attached.keys.filter { it.state != Call.STATE_DISCONNECTED && it.parent == null }
    }

    val current: Call?
        get() =
            available().maxByOrNull {
                when (it.state) {
                    // A caller kept quiet must not take the screen from someone you talk to.
                    Call.STATE_RINGING -> if (ScreeningService.silenced(it.number())) 2 else 6
                    Call.STATE_DIALING,
                    Call.STATE_CONNECTING,
                    Call.STATE_SELECT_PHONE_ACCOUNT -> 5
                    Call.STATE_ACTIVE -> 4
                    Call.STATE_HOLDING -> 3
                    else -> 1
                }
            }

    val other: Call?
        get() = available().firstOrNull { it != current }

    val canMerge: Boolean
        get() {
            val call = current ?: return false
            return call.state != Call.STATE_RINGING &&
                other != null &&
                (call.conferenceableCalls.isNotEmpty() ||
                    call.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE))
        }

    fun merge() {
        val call = current ?: return
        val with = call.conferenceableCalls.firstOrNull()
        if (with != null) call.conference(with) else call.mergeConference()
    }

    private fun watchVideo(call: Call, video: InCallService.VideoCall?) {
        if (videos[call]?.video === video) return
        videos.remove(call)?.close()
        if (video != null) videos[call] = VideoLink(call, video)
    }

    fun attach(call: Call) {
        if (call in attached) return
        val callback =
            object : Call.Callback() {
                override fun onStateChanged(call: Call, state: Int) {
                    if (state == Call.STATE_DISCONNECTED) cause = call.details.disconnectCause
                    if (state == Call.STATE_DISCONNECTED) takeOver(call)
                    publish()
                }

                override fun onPostDialWait(call: Call, remainingPostDialSequence: String) {
                    if (remainingPostDialSequence.isBlank()) waiting.remove(call)
                    else waiting[call] = remainingPostDialSequence
                }

                override fun onConnectionEvent(call: Call, event: String, extras: Bundle?) {
                    val says =
                        when (event) {
                            "android.telecom.event.CALL_MERGE_FAILED" -> "Couldn’t merge the calls"
                            "android.telecom.event.CALL_HOLD_FAILED" -> "Couldn’t put the call on hold"
                            "android.telecom.event.CALL_SWITCH_FAILED" -> "Couldn’t switch calls"
                            else -> return
                        }
                    service?.let { Toast.makeText(it, says, Toast.LENGTH_LONG).show() }
                }

                override fun onDetailsChanged(call: Call, details: Call.Details) {
                    identify(call)
                    publish()
                }

                override fun onVideoCallChanged(call: Call, video: InCallService.VideoCall?) {
                    watchVideo(call, video)
                    publish()
                }

                override fun onConferenceableCallsChanged(call: Call, others: List<Call>) =
                    publish()

                override fun onChildrenChanged(call: Call, children: List<Call>) = publish()

                override fun onParentChanged(call: Call, parent: Call?) = publish()
            }
        attached[call] = callback
        cause = null
        call.registerCallback(callback)
        watchVideo(call, call.videoCall)
        identify(call)
        publish()
    }

    /** Shows in the alert that recording started or stopped. */
    fun recordingChanged() = publish()

    fun detach(call: Call) {
        attached.remove(call)?.let { call.unregisterCallback(it) }
        service?.let { IfMissed.over(it, call, people[call]) }
        takeOver(call)
        Asks.of.remove(call)
        people.remove(call)
        strangers.remove(call)
        hints.remove(call)
        waiting.remove(call)
        if (opened === call) opened = null
        videos.remove(call)?.close()
        lookups.remove(call)
        publish()
    }

    /** Sends the digits that waited, or lets them go. */
    fun sendWaiting(call: Call, yes: Boolean) {
        waiting.remove(call)
        call.postDialContinue(yes)
    }

    fun release() {
        attached.forEach { (call, cb) -> call.unregisterCallback(cb) }
        attached.clear()
        service?.let { app.chirl.recording.CallRecorder.follow(it, null) }
        people.clear()
        strangers.clear()
        hints.clear()
        Asks.of.clear()
        instead = null
        waiting.clear()
        opened = null
        videos.values.forEach { it.close() }
        videos.clear()
        lookups.clear()
        publish()
        ear?.use(false)
        service = null
        audio = null
    }

    private fun publish() {
        revision++
        sense()
        val ctx = service ?: return
        app.chirl.recording.CallRecorder.follow(ctx, current)
        val manager = ctx.getSystemService(NotificationManager::class.java)
        val call = current
        if (call == null) {
            manager.cancel(ALERT)
            return
        }
        val ringing = call.state == Call.STATE_RINGING
        // The person asked not to be disturbed by callers like this one.
        val silenced = ringing && ScreeningService.silenced(call.number())
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Calls", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
            }
        )
        // Once answered, the alert stays in the panel without covering the call screen.
        manager.deleteNotificationChannel(OLD_ONGOING)
        manager.createNotificationChannel(
            NotificationChannel(ONGOING, "Call in progress", NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
            }
        )
        val open =
            PendingIntent.getActivity(
                ctx,
                0,
                Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        // Opens the call with its quick replies. A hidden number cannot be texted.
        val reply =
            call.number().takeIf { ringing && !silenced && it.isNotBlank() && call.details.can(Call.Details.CAPABILITY_RESPOND_VIA_TEXT) }?.let {
                Notification.Action.Builder(
                        null,
                        "Text back",
                        PendingIntent.getActivity(
                            ctx,
                            1,
                            Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(REPLY, true),
                            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                        ),
                    )
                    .build()
            }
        fun action(key: String): PendingIntent {
            val id = System.identityHashCode(call)
            return PendingIntent.getBroadcast(
                ctx,
                id,
                Intent(ctx, CallActionReceiver::class.java).setAction(key).putExtra("id", id),
                PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val caption = if (people[call] == null) displayNumber(ctx, call.title()) else call.title()
        val line = call.details.accountHandle?.takeIf { accounts(ctx).size > 1 }?.let { "on " + lineLabel(ctx, it) }
        val sound = audio ?: ctx.callAudioState
        val muted = sound?.isMuted == true
        val route = sound?.route
        val holding = call.state == Call.STATE_HOLDING
        val recording = app.chirl.recording.CallRecorder.session != null
        val status =
            listOfNotNull(
                    when {
                        holding -> "On hold"
                        recording -> "Recording this call"
                        else -> "Call in progress"
                    },
                    "Muted".takeIf { muted && !holding },
                    when (route) {
                        CallAudioState.ROUTE_SPEAKER -> "On speaker"
                        CallAudioState.ROUTE_BLUETOOTH -> "On Bluetooth"
                        else -> null
                    },
                )
                .joinToString(", ")
        fun builder() =
            Notification.Builder(ctx, if (ringing && !showing && !silenced) CHANNEL else ONGOING)
                .setSmallIcon(R.drawable.ic_stat_call)
                .setColor(ctx.getColor(R.color.ic_launcher_background))
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setContentIntent(open)
                .setCategory(Notification.CATEGORY_CALL)
        val note =
            builder()
                .setContentTitle(
                    when {
                        silenced -> "Silenced call"
                        ringing -> if (call.video) "Incoming video call" else "Incoming call"
                        else -> caption
                    }
                )
                .setContentText(if (ringing) listOfNotNull(caption, line).joinToString(", ") else status)
                .setLargeIcon(faceIcon(ctx, people[call]))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
        // Telecom binds this service. Ongoing calls don't run in a foreground service.
        val fullScreen = ringing && !silenced && (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent())
        if (fullScreen) note.setFullScreenIntent(open, true)
        if (Build.VERSION.SDK_INT >= 31 && fullScreen) {
            val who = alertPerson(ctx, caption, people[call])
            // The style has its own title, so this line says the rest.
            note.setContentText(hints[call] ?: listOfNotNull(if (call.video) "Incoming video call" else "Incoming call", line).joinToString(", "))
            note.setStyle(
                Notification.CallStyle.forIncomingCall(who, action("decline"), action("answer"))
                    .setIsVideo(call.video)
                    .setAnswerButtonColorHint(ctx.getColor(R.color.ic_launcher_background))
                    .setDeclineButtonColorHint(CallColors.End.toArgb())
            )
            reply?.let(note::addAction)
        } else if (ringing) {
            note.addAction(0, "Decline", action("decline"))
            reply?.let(note::addAction)
            note.addAction(0, "Answer", action("answer"))
        } else {
            fun button(icon: Int, label: String, intent: PendingIntent) =
                Notification.Action.Builder(Icon.createWithResource(ctx, icon), label, intent).build()
            val bluetooth = ((sound?.supportedRouteMask ?: 0) and CallAudioState.ROUTE_BLUETOOTH) != 0
            val controls =
                listOf(
                    if (holding) button(R.drawable.ic_stat_call, "Resume", action("resume"))
                    else if (muted) button(R.drawable.ic_call_mic_off, "Unmute", action("mute"))
                    else button(R.drawable.ic_call_mic, "Mute", action("mute")),
                    // With Bluetooth there are three places for the sound, and the call screen asks.
                    if (bluetooth) button(R.drawable.ic_call_speaker, "Audio", open)
                    else
                        button(
                            R.drawable.ic_call_speaker,
                            if (route == CallAudioState.ROUTE_SPEAKER) "Speaker off" else "Speaker",
                            action("speaker"),
                        ),
                )
            val connected = call.details.connectTimeMillis
            fun timed(b: Notification.Builder) =
                b.apply {
                    if (call.state == Call.STATE_ACTIVE && connected > 0)
                        setWhen(connected).setShowWhen(true).setUsesChronometer(true)
                }
            timed(note)
            // The lock screen gets the buttons and the clock, but not the name.
            note.setPublicVersion(
                timed(builder().setContentTitle("Call in progress").setContentText(status))
                    .apply { controls.forEach { addAction(it) } }
                    .addAction(button(R.drawable.ic_call_end, "End", action("end")))
                    .build()
            )
            // Android draws the call pill in the status bar only for its call style, which needs
            // a full-screen intent. The alert is quiet, so the intent never opens anything itself.
            val pill = Build.VERSION.SDK_INT >= 31 && (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent())
            val plain = note.build()
            if (pill) {
                val who = alertPerson(ctx, caption, people[call])
                note.setFullScreenIntent(open, false)
                    .setStyle(Notification.CallStyle.forOngoingCall(who, action("end")))
                controls.forEach { note.addAction(it) }
            } else {
                controls.forEach { note.addAction(it) }
                note.addAction(button(R.drawable.ic_call_end, "End", action("end")))
            }
            if (manager.areNotificationsEnabled()) {
                try {
                    manager.notify(ALERT, note.build())
                } catch (_: IllegalArgumentException) {
                    // Some Android version refused the call style. The plain alert has the same buttons.
                    manager.notify(ALERT, Notification.Builder.recoverBuilder(ctx, plain).apply {
                        controls.forEach { addAction(it) }
                        addAction(button(R.drawable.ic_call_end, "End", action("end")))
                    }.build())
                }
            }
            return
        }
        if (manager.areNotificationsEnabled()) manager.notify(ALERT, note.build())
        // Once for each call. Someone who puts the screen away must not get it back at once.
        else if (ringing && !silenced && opened !== call) {
            opened = call
            openCall(ctx)
        }
    }

    private val tones = Handler(Looper.getMainLooper())
    private var sounding: Call? = null
    private val hush = Runnable {
        sounding?.stopDtmfTone()
        sounding = null
    }

    /** False when the call cannot take digits now, so the screen does not show them as sent. */
    fun sendDtmf(digit: Char): Boolean {
        val call = current?.takeIf { it.state == Call.STATE_ACTIVE || it.state == Call.STATE_DIALING } ?: return false
        // A quick second key ends the first tone, or its own would be cut short.
        tones.removeCallbacks(hush)
        hush.run()
        call.playDtmfTone(digit)
        sounding = call
        tones.postDelayed(hush, 160)
        return true
    }
}

fun Call.number(): String =
    if (details.handlePresentation == TelecomManager.PRESENTATION_ALLOWED)
        details.handle?.schemeSpecificPart.orEmpty()
    else ""

fun Call.caption(): String =
    if (number().isBlank()) "Private caller"
    else details.callerDisplayName?.toString()?.takeIf { it.isNotBlank() } ?: number()

/** The saved name if there is one. */
fun Call.title(): String =
    if (details.hasProperty(Call.Details.PROPERTY_CONFERENCE))
        children.map { it.title() }.ifEmpty { listOf("Group call") }.joinToString(", ")
    else CallRegistry.people[this]?.name ?: caption()

class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val call = CallRegistry.current ?: return
        if (intent.getIntExtra("id", 0) != System.identityHashCode(call)) return
        when (intent.action) {
            "answer" ->
                if (call.state == Call.STATE_RINGING) {
                    // An alert can't ask for the camera, so without it a video call starts as voice.
                    call.answer(
                        if (call.video && context.cameraAllowed()) call.details.videoState
                        else VideoProfile.STATE_AUDIO_ONLY
                    )
                    openCall(context)
                }
            "decline" -> if (call.state == Call.STATE_RINGING) call.reject(false, null)
            "end" -> if (call.state != Call.STATE_RINGING) call.disconnect()
            "resume" -> if (call.state == Call.STATE_HOLDING) call.unhold()
            "mute" -> CallRegistry.service?.let { it.setMuted((CallRegistry.audio ?: it.callAudioState)?.isMuted != true) }
            "speaker" ->
                CallRegistry.service?.let {
                    val route = (CallRegistry.audio ?: it.callAudioState)?.route
                    it.setAudioRoute(
                        if (route == CallAudioState.ROUTE_SPEAKER) CallAudioState.ROUTE_WIRED_OR_EARPIECE
                        else CallAudioState.ROUTE_SPEAKER
                    )
                }
        }
    }
}

/** Asks the call screen to open with its quick replies. */
private const val REPLY = "reply"

class CallActivity : ComponentActivity() {
    private var replying by mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(REPLY, false)) replying = true
    }

    /** The page after a call is open, perhaps with a note that is half written. */
    private var after = false

    override fun onRestart() {
        super.onRestart()
        // The call ended while this was out of sight, so there is nothing left to show.
        if (CallRegistry.current == null && !after) finish()
    }

    override fun onStart() {
        super.onStart()
        CallRegistry.screen(true)
    }

    override fun onStop() {
        CallRegistry.screen(false)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) replying = intent.getBooleanExtra(REPLY, false)
        setContent {
            // Shown at once with the defaults. Saved choices follow a moment later.
            val prefs by
                produceState(Preferences()) {
                    try {
                        value = deviceRepositories(applicationContext).settings.preferences()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Locked storage must not stop a call.
                    }
                }
            ConnectTheme(prefs.theme, prefs.reducedMotion, prefs.haptics, prefs.wallpaper, prefs.black) { CallFit {
                val call = CallRegistry.current
                val revision = CallRegistry.revision
                // Kept from the last moment of the call, because Android forgets it at once.
                var last by remember { mutableStateOf<Ended?>(null) }
                var since by remember { mutableLongStateOf(0L) }
                if (call != null) {
                    val line =
                        remember(call, revision) {
                            call.details.accountHandle?.takeIf { accounts(this).size > 1 }?.let { lineLabel(this, it) }
                        }
                    val started = call.details.connectTimeMillis
                    val now = Ended(call.title(), CallRegistry.people[call], call.number(), line, 0, call.details.accountHandle)
                    SideEffect {
                        after = false
                        last = now
                        since = started
                    }
                    VoiceScreen(call, revision, replying = replying, replied = { replying = false }) { finish() }
                } else {
                    val ended =
                        remember {
                            val talked = if (since > 0) (System.currentTimeMillis() - since) / 1000 else 0
                            last?.let {
                                Ended(it.name, it.person, it.number, it.line, talked, it.account, endWords(CallRegistry.cause), since)
                            }
                        }
                    SideEffect { after = true }
                    LaunchedEffect(Unit) {
                        val number = IfMissed.write ?: return@LaunchedEffect
                        IfMissed.write = null
                        openChat(this@CallActivity, number)
                        finish()
                    }
                    if (ended != null) CallEnded(ended, rememberUnlocked()) { finish() }
                    else LaunchedEffect(Unit) { finish() }
                }
            } }
        }
    }
}
