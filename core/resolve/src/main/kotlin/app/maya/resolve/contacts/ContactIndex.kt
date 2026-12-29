package app.maya.resolve.contacts

import app.maya.contracts.ContactRef
import app.maya.text.PhoneticFold

/**
 * Contact index built from `ContactsPort`. Base design §4.4 ("Index (refreshed on change): Tamil and
 * Devanagari → Latin, phonetic fold, emoji strip, relation/honorific tokens, `hasWhatsApp` from the
 * contact").
 *
 * Relation aliases ("mom"/"amma"/"அம்மா"/"माँ" → "amma"; "dad"/"appa"/"அப்பா"/"पापा" → "appa") are
 * PhoneticFold's canonical owners, so a relation word matches any contact folding to that owner;
 * no account-pref alias list is needed. Honorifics and emoji are dropped by the same fold.
 */
class ContactIndex private constructor(val entries: List<IndexedContact>) {
    /** True when no contact was indexed. */
    val isEmpty: Boolean get() = entries.isEmpty()

    /** Indexed contacts in input order. */
    val contacts: List<ContactRef> get() = entries.map { it.ref }

    companion object {
        /** Builds an index over [contacts]; display names and aliases fold through [PhoneticFold]. */
        fun build(contacts: List<ContactRef>): ContactIndex {
            val entries = contacts.mapNotNull { ref ->
                val tokens = PhoneticFold.words(ref.displayName)
                if (tokens.isEmpty()) null else IndexedContact(ref, tokens, tokens.joinToString(" "))
            }
            return ContactIndex(entries)
        }
    }
}

/** One indexed contact: the display ref, its fold tokens and its folded name. Base design §4.4. */
data class IndexedContact(val ref: ContactRef, val tokens: List<String>, val fold: String) {
    /** True when the contact is known to have a WhatsApp raw contact. Base design §4.4. */
    val hasWhatsApp: Boolean get() = ref.hasWhatsApp
}
