package app.maya.testkit

import app.maya.contracts.ContactRef
import app.maya.contracts.ContactsPort

/** In-memory contact list; records each access and looks up by [ContactRef.contactId]. */
class FakeContactsPort(contacts: List<ContactRef> = emptyList()) : ContactsPort {
    var contacts: List<ContactRef> = contacts
    var allCalls = 0
        private set
    val idLookups = mutableListOf<Long>()

    override fun all(): List<ContactRef> {
        allCalls++
        return contacts
    }

    override fun byId(id: Long): ContactRef? {
        idLookups += id
        return contacts.firstOrNull { it.contactId == id }
    }
}
