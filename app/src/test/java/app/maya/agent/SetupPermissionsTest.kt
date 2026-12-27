package app.maya.agent

import android.Manifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SetupPermissionsTest {
    /** Granted at install time, so no setup button is needed. */
    private val installTime = setOf(
        Manifest.permission.INTERNET,
        Manifest.permission.MODIFY_AUDIO_SETTINGS,
        Manifest.permission.WAKE_LOCK,
        Manifest.permission.VIBRATE,
        Manifest.permission.FOREGROUND_SERVICE,
        Manifest.permission.FOREGROUND_SERVICE_MICROPHONE,
        "com.android.alarm.permission.SET_ALARM",
        Manifest.permission.RECEIVE_BOOT_COMPLETED,
    )

    private fun declaredPermissions(): Set<String> {
        // Unit tests run from the module directory.
        val manifest = File("src/main/AndroidManifest.xml").readText()
        return Regex("""<uses-permission\s+android:name="([^"]+)"""").findAll(manifest).map { it.groupValues[1] }.toSet()
    }

    @Test
    fun everyRuntimePermissionInTheManifestHasASetupButton() {
        val declared = declaredPermissions()
        assertTrue("manifest not read", Manifest.permission.RECORD_AUDIO in declared)
        val requested = SetupPermissions.MICROPHONE + SetupPermissions.CONTACTS_AND_CALLS +
            SetupPermissions.NOTIFICATIONS + SetupPermissions.EXACT_ALARMS +
            SetupPermissions.BATTERY_OPTIMIZATIONS
        // A new permission must either be granted at install time or get a button on the setup screen.
        assertEquals(emptySet<String>(), declared - installTime - requested.toSet())
        assertEquals(emptySet<String>(), requested.toSet() - declared)
    }

    @Test
    fun contactsAndCallsAsksOnlyForWhatIsStillMissing() {
        val granted = setOf(Manifest.permission.READ_CONTACTS)
        assertEquals(
            listOf(Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS),
            SetupPermissions.missing(SetupPermissions.CONTACTS_AND_CALLS) { it in granted },
        )
        assertEquals(emptyList<String>(), SetupPermissions.missing(SetupPermissions.CONTACTS_AND_CALLS) { true })
    }
}
