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

    /** The entries of [wanted] not granted yet, in order, so one request asks for exactly those. */
    fun missing(wanted: List<String>, isGranted: (String) -> Boolean): List<String> = wanted.filterNot(isGranted)
}
