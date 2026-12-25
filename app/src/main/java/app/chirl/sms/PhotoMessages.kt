package app.chirl.sms

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Mms
import app.chirl.sms.Trash.Companion.CHUNK
import app.chirl.sms.Trash.Companion.PART_COLUMNS
import app.chirl.sms.Trash.Companion.PHOTO_COLUMNS

/** Whole photo messages in Android's store, for Trash and for backups. */
internal class PhotoMessages(private val context: Context) {
    private val resolver = context.contentResolver

    /** Received and sent ones, oldest first. Not those still on their way. */
    fun all(): List<TrashedMessage> =
        rows(
                Mms.CONTENT_URI,
                arrayOf("_id") + PHOTO_COLUMNS,
                "msg_box IN (${Mms.MESSAGE_BOX_INBOX}, ${Mms.MESSAGE_BOX_SENT}) AND m_type IN ($M_SENT, $M_RECEIVED)",
            )
            .map { TrashedMessage(true, it.getValue("_id").toLong(), it - "_id") }
            .sortedBy { it.values["date"]?.toLongOrNull() ?: 0 }

    /**
     * Adds who it is with and its parts. [file] gives a readable picture its number. One that Android
     * has already lost gets none.
     */
    fun whole(message: TrashedMessage, members: Map<Long, List<String>>, file: (Long) -> Int): TrashedMessage {
        val uri = ContentUris.withAppendedId(Mms.CONTENT_URI, message.id)
        val addresses = rows(Uri.withAppendedPath(uri, "addr"), arrayOf("address", "charset", "type"), null)
        return message.copy(
            recipients =
                members[message.values["thread_id"]?.toLongOrNull()].orEmpty().ifEmpty {
                    addresses.mapNotNull { it["address"] }.distinct()
                },
            addresses = addresses,
            parts =
                rows(Uri.withAppendedPath(uri, "part"), arrayOf("_id", "_data") + PART_COLUMNS, null).map { row ->
                    val id = row.getValue("_id").toLong()
                    val there =
                        row["_data"] != null &&
                            try {
                                resolver.openInputStream(partUri(id))?.use { true } == true
                            } catch (_: java.io.FileNotFoundException) {
                                false
                            }
                    TrashedPart(row - "_id" - "_data", if (there) file(id) else null)
                },
        )
    }

    /** Puts one message back, all of it or nothing. [files] are the bytes of its parts, in order. */
    fun put(message: TrashedMessage, thread: Long, files: List<ByteArray?>): Uri {
        val uri =
            requireNotNull(
                resolver.insert(Mms.CONTENT_URI, values(message.values - "thread_id").apply { put(Mms.THREAD_ID, thread) })
            )
        val target = ContentUris.withAppendedId(Mms.CONTENT_URI, ContentUris.parseId(uri))
        try {
            message.addresses.forEach {
                requireNotNull(resolver.insert(Uri.withAppendedPath(target, "addr"), values(it)))
            }
            message.parts.zip(files).forEach { (part, bytes) ->
                val saved = requireNotNull(resolver.insert(Uri.withAppendedPath(target, "part"), values(part.values)))
                if (bytes != null) resolver.openOutputStream(saved)!!.use { it.write(bytes) }
            }
        } catch (e: Exception) {
            resolver.delete(target, null, null)
            throw e
        }
        return target
    }

    private fun values(map: Map<String, String>) =
        ContentValues().apply { map.forEach { (name, value) -> put(name, value) } }

    private fun rows(uri: Uri, columns: Array<String>, where: String?): List<Map<String, String>> =
        resolver.query(uri, columns, where, null, null)?.use {
            buildList {
                while (it.moveToNext())
                    add(buildMap { columns.forEachIndexed { i, name -> it.getString(i)?.let { value -> put(name, value) } } })
            }
        } ?: error("Messages unavailable")

    private companion object {
        const val M_SENT = 128
        const val M_RECEIVED = 132
    }
}
