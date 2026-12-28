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
    fun setupGuidePhotosAreBundledAndKeyLinkIsHttps() {
        assertEquals(12, SetupGuide.STEPS.size)
        assertEquals(SetupGuide.STEPS.size, SetupGuide.STEPS.map { it.imageFile }.toSet().size)
        SetupGuide.STEPS.forEach { step ->
            assertTrue("missing drawable ${step.imageFile}", File("src/main/res/drawable-nodpi/${step.imageFile}").isFile)
            assertTrue("blank caption for ${step.imageFile}", step.caption.isNotBlank())
        }
        assertEquals(5, SetupGuide.RESTRICTED_START)
        assertEquals(8, SetupGuide.ASSISTANT_START)
        assertTrue(SetupGuide.SARVAM_KEY_URL.startsWith("https://"))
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

    @Test
    fun formatsStatusSummaryAndContactsPartialStatus() {
        assertEquals("Required: 3/3 active  ·  Optional: 2/5 active", SetupPermissions.statusSummary(3, 3, 2, 5))
        val full = SetupPermissions.contactsStatus { true }
        assertEquals("Active (3/3)", full.label)
        assertTrue(full.allGranted)
        val partial = SetupPermissions.contactsStatus { it == Manifest.permission.READ_CONTACTS }
        assertEquals("Partial (1/3)", partial.label)
        assertEquals(listOf("Calls", "Answer calls"), partial.missingLabels)
        val none = SetupPermissions.contactsStatus { false }
        assertEquals("Off", none.label)
    }
}
