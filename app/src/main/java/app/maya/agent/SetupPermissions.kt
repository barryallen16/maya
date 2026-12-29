package app.maya.agent

import android.Manifest

object SetupPermissions {
    val MICROPHONE = listOf(Manifest.permission.RECORD_AUDIO)

    val CONTACTS_AND_CALLS = listOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.ANSWER_PHONE_CALLS,
    )

    val NOTIFICATIONS = listOf(Manifest.permission.POST_NOTIFICATIONS)

    val EXACT_ALARMS = listOf(Manifest.permission.SCHEDULE_EXACT_ALARM)

    val BATTERY_OPTIMIZATIONS = listOf(Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)

    data class ContactsPermStatus(val label: String, val grantedCount: Int, val missingLabels: List<String>) {
        val allGranted: Boolean get() = grantedCount == 3
    }

    fun contactsStatus(isGranted: (String) -> Boolean): ContactsPermStatus {
        val items = listOf(
            Manifest.permission.READ_CONTACTS to "Contacts",
            Manifest.permission.CALL_PHONE to "Calls",
            Manifest.permission.ANSWER_PHONE_CALLS to "Answer calls",
        )
        val missing = items.filterNot { isGranted(it.first) }.map { it.second }
        val granted = items.size - missing.size
        val label = when (granted) {
            items.size -> "Active (3/3)"
            0 -> "Off"
            else -> "Partial ($granted/3)"
        }
        return ContactsPermStatus(label, granted, missing)
    }

    fun statusSummary(requiredDone: Int, requiredTotal: Int, optionalDone: Int, optionalTotal: Int): String =
        "Required: $requiredDone/$requiredTotal active  ·  Optional: $optionalDone/$optionalTotal active"

    fun missing(wanted: List<String>, isGranted: (String) -> Boolean): List<String> = wanted.filterNot(isGranted)
}
