package app.maya.agent

import android.Manifest

/**
 * Runtime permissions the setup screen asks for, one list per button. They live outside
 * [MainActivity] so a unit test can check them against the manifest: the user cannot tap a system
 * prompt Maya never shows, so every runtime permission the app declares needs a button here.
 */
object SetupPermissions {
    val MICROPHONE = listOf(Manifest.permission.RECORD_AUDIO)

    /**
     * READ_CONTACTS matches spoken names on the phone; CALL_PHONE places a confirmed call without the
     * dialer screen; ANSWER_PHONE_CALLS lets "answer" and "end" go through Telecom. The last two share
     * the Phone permission group, so they cost one system dialog.
     */
    val CONTACTS_AND_CALLS = listOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.ANSWER_PHONE_CALLS,
    )

    /** Reminder notifications (a runtime dialog from Android 13); Maya also says reminders aloud. */
    val NOTIFICATIONS = listOf(Manifest.permission.POST_NOTIFICATIONS)

    /**
     * Exact reminder times. Not a dialog: the button opens the "Alarms & reminders" settings page.
     * Android 14 and later no longer grant it at install; without it a reminder is set as an alarm
     * in the clock app instead.
     */
    val EXACT_ALARMS = listOf(Manifest.permission.SCHEDULE_EXACT_ALARM)

    val BATTERY_OPTIMIZATIONS = listOf(Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)

    /** The entries of [wanted] not granted yet, in order, so one request asks for exactly those. */
    fun missing(wanted: List<String>, isGranted: (String) -> Boolean): List<String> = wanted.filterNot(isGranted)
}
