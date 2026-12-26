package app.chirl.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactTargetTest {
    private val google = ContactTarget.Synced("asha@gmail.com", "com.google", "Google")
    private val work = ContactTarget.Synced("asha@company.com", "com.microsoft.office", "Outlook")
    private val options = AccountOptions(systemDefault = null, synced = listOf(google, work))

    @Test
    fun prefKeysRoundTripAndIgnoreMalformedInput() {
        assertEquals(ContactTarget.Chirl, parseContactTarget(ContactTarget.Chirl.prefKey()))
        assertEquals(ContactTarget.Device, parseContactTarget(ContactTarget.Device.prefKey()))
        val parsed = parseContactTarget(google.prefKey()) as ContactTarget.Synced
        assertEquals(google.name, parsed.name)
        assertEquals(google.type, parsed.type)
        assertNull(parseContactTarget(""))
        assertNull(parseContactTarget("invalid-without-newline"))
        assertNull(parseContactTarget("\nonlyname"))
        assertNull(parseContactTarget("onlytype\n"))
    }

    @Test
    fun fallsBackToChirlWithoutWriteAccess() {
        assertEquals(
            ContactTarget.Chirl,
            chooseContactTarget(google.prefKey(), options.copy(systemDefault = google), canWrite = false),
        )
        assertEquals(
            ContactTarget.Chirl,
            chooseContactTarget("device", options, canWrite = false),
        )
    }

    @Test
    fun respectsRememberedChoiceWhenStillAvailable() {
        assertEquals(work, chooseContactTarget(work.prefKey(), options, canWrite = true))
        assertEquals(ContactTarget.Device, chooseContactTarget("device", options, canWrite = true))
        assertEquals(ContactTarget.Chirl, chooseContactTarget("chirl", options, canWrite = true))
    }

    @Test
    fun fallsBackGracefullyWhenRememberedAccountWasRemoved() {
        val gone = ContactTarget.Synced("old@gmail.com", "com.google")
        assertEquals(
            work,
            chooseContactTarget(gone.prefKey(), options.copy(systemDefault = work), canWrite = true),
        )
        assertEquals(google, chooseContactTarget(gone.prefKey(), options, canWrite = true))
        assertEquals(ContactTarget.Device, chooseContactTarget(gone.prefKey(), AccountOptions(), canWrite = true))
    }

    @Test
    fun prefersSystemDefaultOverContactCountRanking() {
        assertEquals(work, chooseContactTarget("", options.copy(systemDefault = work), canWrite = true))
        assertEquals(
            ContactTarget.Device,
            chooseContactTarget("", options.copy(systemDefault = ContactTarget.Device), canWrite = true),
        )
        assertEquals(google, chooseContactTarget("", options, canWrite = true))
        assertEquals(ContactTarget.Device, chooseContactTarget("", AccountOptions(), canWrite = true))
    }

    @Test
    fun ranksSyncedAccountsByCountThenGoogleThenName() {
        val ranked =
            rankSyncedAccounts(
                counts = mapOf(
                    ("com.outlook" to "z@outlook.com") to 10,
                    ("com.google" to "b@gmail.com") to 10,
                    ("com.google" to "a@gmail.com") to 10,
                    ("bitfire.at.davdroid" to "me@nextcloud.org") to 50,
                    ("" to "blank@type.com") to 99,
                ),
                labels = mapOf("com.outlook" to "Outlook Mail"),
            )
        assertEquals(
            listOf(
                ContactTarget.Synced("me@nextcloud.org", "bitfire.at.davdroid", "DAVx5"),
                ContactTarget.Synced("a@gmail.com", "com.google", "Google"),
                ContactTarget.Synced("b@gmail.com", "com.google", "Google"),
                ContactTarget.Synced("z@outlook.com", "com.outlook", "Outlook Mail"),
            ),
            ranked,
        )
    }

    @Test
    fun parsesWhatsAppJidsSafely() {
        assertEquals("+919876543210", parseWhatsAppJid("919876543210@s.whatsapp.net"))
        assertEquals("+14155550123", parseWhatsAppJid(" +14155550123@s.whatsapp.net "))
        assertEquals("+447700900123", parseWhatsAppJid("447700900123"))
        assertNull(parseWhatsAppJid(null))
        assertNull(parseWhatsAppJid(""))
        assertNull(parseWhatsAppJid("12345@s.whatsapp.net"))
        assertNull(parseWhatsAppJid("1234567890123456@s.whatsapp.net"))
        assertNull(parseWhatsAppJid("not-a-number@s.whatsapp.net"))
    }
}
