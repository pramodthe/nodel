package app.brain2.memory.sources

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The user's starred contacts, for memory: each as one line, e.g. "Contact (starred): Anna Silva. Also called Ana.
 * Works at Studio Lisboa as Architect. Birthday: 12 March." (the user's own address book, so the author is the user).
 *
 * Only starred contacts, because each one is a learning call. Phone numbers and email addresses are not copied: the phone
 * tools look them up on the phone when a call or message needs one. Read on this phone only, with the contacts
 * permission; without it, nothing changes in memory.
 */
class ContactsConnector(private val context: Context) : Connector {
    override val prefix = PREFIX

    override suspend fun items(): List<SourceItem>? {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val cr = context.contentResolver
                val starred = cr.query(ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                    "${ContactsContract.Contacts.STARRED} = 1", null, null)?.use { c ->
                    buildList<Triple<Long, String, String>> {
                        while (c.moveToNext()) {
                            val name = c.getString(2)?.trim()
                            if (!name.isNullOrEmpty()) add(Triple(c.getLong(0), c.getString(1).orEmpty(), name))
                        }
                    }
                } ?: return@runCatching null
                starred.map { (id, lookup, name) ->
                    val d = details(id)
                    SourceItem(
                        id = PREFIX + (lookup.ifEmpty { id.toString() }).replace(Regex("[^A-Za-z0-9._-]"), "_").take(80),
                        text = text(name, d.nicknames, d.company, d.jobTitle, d.birthday),
                        kind = "contact",
                        title = name,
                    )
                }
            }.getOrNull()
        }
    }

    private data class Details(val nicknames: List<String>, val company: String?, val jobTitle: String?, val birthday: String?)

    // A contact's nicknames, work and birthday, from its data rows.
    private fun details(contactId: Long): Details {
        val nick = mutableListOf<String>(); var company: String? = null; var job: String? = null; var birthday: String? = null
        context.contentResolver.query(ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA4),
            "${ContactsContract.Data.CONTACT_ID} = ?", arrayOf(contactId.toString()), null)?.use { c ->
            while (c.moveToNext()) when (c.getString(0)) {
                CommonDataKinds.Nickname.CONTENT_ITEM_TYPE -> c.getString(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { nick += it }
                CommonDataKinds.Organization.CONTENT_ITEM_TYPE -> { company = c.getString(1)?.trim()?.ifEmpty { null } ?: company; job = c.getString(3)?.trim()?.ifEmpty { null } ?: job }
                CommonDataKinds.Event.CONTENT_ITEM_TYPE -> if (c.getInt(2) == CommonDataKinds.Event.TYPE_BIRTHDAY) birthday = c.getString(1)?.trim()
            }
        }
        return Details(nick.distinct(), company, job, birthday)
    }

    companion object {
        const val PREFIX = "contact-"

        /**
         * One contact as the line memory reads.
         *
         * @param birthday As the address book stores it, e.g. "1990-03-12" or "--03-12" (no year).
         * @return e.g. "Contact (starred): Anna Silva. Also called Ana. Works at Studio Lisboa as Architect. Birthday: 12 March."
         */
        fun text(name: String, nicknames: List<String>, company: String?, jobTitle: String?, birthday: String?): String = buildString {
            append("Contact (starred): ").append(name.trimEnd('.')).append('.')
            nicknames.filter { !it.equals(name, true) }.takeIf { it.isNotEmpty() }?.let { append(" Also called ").append(it.joinToString(", ")).append('.') }
            when {
                company != null && jobTitle != null -> append(" Works at $company as $jobTitle.")
                company != null -> append(" Works at $company.")
                jobTitle != null -> append(" Works as $jobTitle.")
            }
            birthday?.let(::birthdayWords)?.let { append(" Birthday: ").append(it).append('.') }
        }

        // "1990-03-12" → "12 March 1990"; "--03-12" → "12 March"; anything else as it is.
        private fun birthdayWords(b: String): String {
            val m = Regex("""^(?:(\d{4})|-)-(\d{2})-(\d{2})$""").matchEntire(b.trim()) ?: return b
            val monthNumber = m.groupValues[2].toInt().takeIf { it in 1..12 } ?: return b
            val month = java.time.Month.of(monthNumber).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
            val year = m.groupValues[1].takeIf { it.isNotEmpty() }?.let { " $it" }.orEmpty()
            return "${m.groupValues[3].toInt()} $month$year"
        }
    }
}
