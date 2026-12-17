package dev.connect.app

import android.os.Build
import android.view.HapticFeedbackConstants as Buzz
import android.view.View
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/**
 * Touch feedback in four strengths. Newer constants, such as the ones for sliding over steps, are
 * dropped without a sound on some phones, OnePlus among them. These older ones play everywhere, and
 * Android still leaves them out when touch feedback is off in its settings.
 *
 * A light tick is for controls and steps, a firm one for calls and swipes, the long press for
 * holding, and the refusal for something that went wrong. Opening a plain row stays silent.
 */
internal class Feel(private val view: View, private val on: Boolean) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        if (on) view.performHapticFeedback(constant(hapticFeedbackType))
    }

    private fun constant(type: HapticFeedbackType) =
        when (type) {
            HapticFeedbackType.SegmentFrequentTick,
            HapticFeedbackType.SegmentTick,
            HapticFeedbackType.TextHandleMove -> Buzz.CLOCK_TICK
            HapticFeedbackType.LongPress -> Buzz.LONG_PRESS
            HapticFeedbackType.VirtualKey,
            HapticFeedbackType.Confirm,
            HapticFeedbackType.GestureThresholdActivate -> Buzz.VIRTUAL_KEY
            HapticFeedbackType.Reject ->
                if (Build.VERSION.SDK_INT >= 30) Buzz.REJECT else Buzz.LONG_PRESS
            else -> Buzz.CONTEXT_CLICK
        }
}
