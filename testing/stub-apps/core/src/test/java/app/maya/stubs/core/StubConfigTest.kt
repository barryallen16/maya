package app.maya.stubs.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The config broadcast's parsing rules and the emulator check. */
class StubConfigTest {
    private val promo = Switch("promo", listOf("off", "on", "sticky"))
    private val surge = Switch("surge")
    private val login = Switch("login_wall", listOf("on", "off"))
    private val delay = Switch("loading_ms", numeric = true, numericDefault = 1200)
    private val spec = ConfigSpec(listOf(promo, surge, login, delay), actions = setOf("mark_paid"))

    @Test fun valuesNormalize() {
        assertEquals("on", surge.normalize("true"))
        assertEquals("on", surge.normalize(" ON "))
        assertEquals("off", surge.normalize("0"))
        assertNull(surge.normalize("sticky"))
        assertEquals("sticky", promo.normalize("Sticky"))
        assertEquals("off", login.normalize("false"))
        assertEquals("on", login.default)
        assertEquals("800", delay.normalize("800"))
        assertNull(delay.normalize("-1"))
        assertNull(delay.normalize("soon"))
        assertEquals("1200", delay.default)
    }

    @Test fun parseCollectsSwitchesActionsAndReset() {
        val u = spec.parse(linkedMapOf("reset" to true, "promo" to "on", "surge" to true, "loading_ms" to 0, "mark_paid" to true))
        assertTrue(u.errors.isEmpty())
        assertTrue(u.reset)
        assertEquals(linkedMapOf("promo" to "on", "surge" to "on", "loading_ms" to "0"), u.set)
        assertEquals(listOf("mark_paid"), u.actions)
        assertTrue(spec.parse(mapOf("reset" to "all")).reset)
        assertFalse(spec.parse(mapOf("mark_paid" to false)).actions.isNotEmpty())
    }

    @Test fun unknownSwitchesAndBadValuesAreRejected() {
        val u = spec.parse(linkedMapOf("promos" to "on", "surge" to "maybe"))
        assertEquals(2, u.errors.size)
        assertTrue(u.errors[0], u.errors[0].startsWith("unknown switch promos"))
        assertTrue(u.errors[1], u.errors[1].startsWith("bad value surge=maybe"))
    }

    @Test fun nonDefaultListsOnlyChangedSwitches() {
        assertEquals(linkedMapOf("promo" to "on", "login_wall" to "off"),
            spec.nonDefault(mapOf("login_wall" to "off", "promo" to "on", "surge" to "off", "loading_ms" to "1200")))
    }

    @Test fun emulatorCheck() {
        assertTrue(Emulator.looksLikeEmulator("ranchu", "sdk_gphone64_arm64", "google/sdk_gphone64_arm64/emu64a:15/AE3A.240806.043/12960925:userdebug/dev-keys", "sdk_gphone64_arm64"))
        assertTrue(Emulator.looksLikeEmulator("goldfish", "sdk_google_phone_x86", "generic/sdk_google_phone_x86/generic_x86:10", "Android SDK built for x86"))
        assertFalse(Emulator.looksLikeEmulator("qcom", "peridot_global", "POCO/peridot_global/peridot:15/AQ3A.240912.001/OS2.0.10.0:user/release-keys", "24069PC21G"))
        assertFalse(Emulator.looksLikeEmulator(null, null, null, null))
    }
}
