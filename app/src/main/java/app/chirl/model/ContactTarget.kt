package app.chirl.model

/**
 * Where a contact is saved: a synced account on the phone (such as Google or DAVx5),
 * the phone's own local contacts database (survives app uninstall), or only in Chirl's
 * encrypted storage.
 */
sealed interface ContactTarget {
    data class Synced(
        val name: String,
        val type: String,
        val label: String = "",
    ) : ContactTarget

    data object Device : ContactTarget

    data object Chirl : ContactTarget
}

/** Writable contact destinations discovered from Android's Contacts Provider. */
data class AccountOptions(
    val systemDefault: ContactTarget? = null,
    val synced: List<ContactTarget.Synced> = emptyList(),
)

/** Compact preference value for [app.chirl.Preferences.saveAccount]. */
fun ContactTarget.prefKey(): String =
    when (this) {
        ContactTarget.Chirl -> "chirl"
        ContactTarget.Device -> "device"
        is ContactTarget.Synced -> "$type\n$name"
    }

/** Restores a preference value saved by [prefKey]. Null means automatic selection. */
fun parseContactTarget(key: String): ContactTarget? =
    when (key) {
        "" -> null
        "chirl" -> ContactTarget.Chirl
        "device" -> ContactTarget.Device
        else -> {
            val split = key.indexOf('\n')
            if (split <= 0 || split == key.lastIndex) null
            else ContactTarget.Synced(key.substring(split + 1), key.substring(0, split))
        }
    }

/**
 * Picks the default save destination for a new contact.
 *
 * Priority when [canWrite] is true:
 * 1. The user's remembered choice in [savedPref], if still available on this phone.
 * 2. The system default account from Android 16+ [AccountOptions.systemDefault].
 * 3. The highest-ranked writable synced account (most contacts, preferring Google on ties).
 * 4. [ContactTarget.Device] (persists across uninstalls in Android's Contacts Provider).
 *
 * Without write access, falls back to [ContactTarget.Chirl].
 */
fun chooseContactTarget(
    savedPref: String,
    options: AccountOptions,
    canWrite: Boolean,
): ContactTarget {
    if (!canWrite) return ContactTarget.Chirl
    when (val saved = parseContactTarget(savedPref)) {
        ContactTarget.Chirl -> return ContactTarget.Chirl
        ContactTarget.Device -> return ContactTarget.Device
        is ContactTarget.Synced -> {
            options.synced.firstOrNull { it.type == saved.type && it.name == saved.name }?.let {
                return it
            }
        }
        null -> Unit
    }
    when (val default = options.systemDefault) {
        is ContactTarget.Synced ->
            return options.synced.firstOrNull {
                it.type == default.type && it.name == default.name
            } ?: default
        ContactTarget.Device -> return ContactTarget.Device
        else -> Unit
    }
    return options.synced.firstOrNull() ?: ContactTarget.Device
}

/**
 * Orders writable synced accounts so the user's primary account appears first:
 * highest contact count, then Google accounts (`com.google`), then alphabetical by name.
 */
fun rankSyncedAccounts(
    counts: Map<Pair<String, String>, Int>,
    labels: Map<String, String>,
): List<ContactTarget.Synced> =
    counts.entries
        .filter { (key, _) -> key.first.isNotBlank() && key.second.isNotBlank() }
        .sortedWith(
            compareByDescending<Map.Entry<Pair<String, String>, Int>> { it.value }
                .thenByDescending { it.key.first == GOOGLE_ACCOUNT_TYPE }
                .thenBy { it.key.second.lowercase() }
        )
        .map { (key, _) ->
            val (type, name) = key
            ContactTarget.Synced(
                name = name,
                type = type,
                label = labels[type].orEmpty().ifBlank { friendlyAccountType(type) },
            )
        }

internal const val GOOGLE_ACCOUNT_TYPE = "com.google"

internal fun friendlyAccountType(type: String): String =
    when {
        type == GOOGLE_ACCOUNT_TYPE -> "Google"
        type.contains("samsung", ignoreCase = true) || type == "com.osp.app.signin" -> "Samsung"
        type.contains("davdroid", ignoreCase = true) || type.contains("davx5", ignoreCase = true) -> "DAVx5"
        type.contains("exchange", ignoreCase = true) || type.contains("office", ignoreCase = true) -> "Exchange"
        type.contains("microsoft", ignoreCase = true) || type.contains("outlook", ignoreCase = true) -> "Outlook"
        else -> ""
    }

/**
 * Extracts an E.164-prefixed phone number from a WhatsApp ContactsContract `DATA1` JID
 * (such as `"919876543210@s.whatsapp.net"`). Returns null if malformed.
 */
fun parseWhatsAppJid(data1: String?): String? {
    val raw = data1?.trim()?.substringBefore('@').orEmpty()
    val digits = raw.filter(Char::isDigit)
    if (digits.length !in 7..15) return null
    return "+$digits"
}
