package app.maya.resolve.contacts

import app.maya.contracts.ContactRef
import app.maya.text.PhoneticFold

class ContactIndex private constructor(val entries: List<IndexedContact>) {
    val isEmpty: Boolean get() = entries.isEmpty()

    val contacts: List<ContactRef> get() = entries.map { it.ref }

    companion object {
        fun build(contacts: List<ContactRef>): ContactIndex {
            val entries = contacts.mapNotNull { ref ->
                val tokens = PhoneticFold.words(ref.displayName)
                if (tokens.isEmpty()) null else IndexedContact(ref, tokens, tokens.joinToString(" "))
            }
            return ContactIndex(entries)
        }
    }
}

data class IndexedContact(val ref: ContactRef, val tokens: List<String>, val fold: String) {
    val hasWhatsApp: Boolean get() = ref.hasWhatsApp
}
