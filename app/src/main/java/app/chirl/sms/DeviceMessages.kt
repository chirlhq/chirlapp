package app.chirl.sms

import android.content.Context
import app.chirl.Interaction
import app.chirl.model.MessageGateway
import java.io.File

internal val Interaction.photo
    get() = id.startsWith("mms-")

private val Interaction.row
    get() = id.substringAfter('-').toLong()

/** Chooses between text and photo messages. */
internal class DeviceMessages(private val context: Context) : MessageGateway {
    private val sms = SmsGateway(context)
    private val mms = MmsGateway(context)

    override suspend fun send(number: String, body: String, photos: List<File>, line: Int) =
        if (photos.isEmpty() && groupMembers(number) == null) sms.send(number, body, line)
        else mms.send(number, body, photos, line)

    override suspend fun retry(event: Interaction, line: Int) =
        if (event.photo) mms.retry(event.row, line) else sms.retry(event.row, line)

    override suspend fun download(event: Interaction) {
        // False means that it is already on its way. A failure shows on the message itself.
        mms.download(event.row)
    }

    override suspend fun markRead(events: List<Interaction>) {
        try {
            val (photos, texts) = events.partition { it.photo }
            sms.markRead(texts.map { it.row })
            mms.markRead(photos.map { it.row })
        } finally {
            events.map { it.thread }.distinct().forEach { hideMessages(context, it) }
        }
    }
}
