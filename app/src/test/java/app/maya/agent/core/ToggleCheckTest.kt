package app.maya.agent.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToggleCheckTest {
    @Test
    fun detectsSimpleOnOffGoalsAndRejectsCompoundOrAmbiguousOnes() {
        assertTrue(ToggleCheck.simple("turn on wifi"))
        assertTrue(ToggleCheck.simple("wifi band karo"))
        assertFalse(ToggleCheck.simple("turn off wifi and open maps"))
        assertFalse(ToggleCheck.simple("turn on wifi or turn off bluetooth"))
        assertNull(ToggleCheck.wanted("open wifi settings"))
        assertNull(ToggleCheck.wanted("don't turn on bluetooth"))
        assertNull(ToggleCheck.wanted("do not disturb off"))
    }

    @Test
    fun confirmsOnlyWhenSwitchFlippedToAskedStateOnMatchingRow() {
        assertTrue(ToggleCheck.confirms("turn on wi-fi", wasOn = false, isOn = true, rowText = "Wi-Fi"))
        assertTrue(ToggleCheck.confirms("turn off dark mode", wasOn = true, isOn = false, rowText = "Dark theme"))
        assertFalse(ToggleCheck.confirms("turn on wifi", wasOn = true, isOn = true, rowText = "Wi-Fi"))
        assertFalse(ToggleCheck.confirms("turn on wifi", wasOn = true, isOn = false, rowText = "Wi-Fi"))
        assertFalse(ToggleCheck.confirms("turn on wifi", wasOn = false, isOn = true, rowText = "Bluetooth"))
        assertFalse(ToggleCheck.confirms("turn off wifi calling", wasOn = true, isOn = false, rowText = "Wi-Fi"))
        assertFalse(ToggleCheck.confirms("turn off bluetooth tethering", wasOn = true, isOn = false, rowText = "Bluetooth"))
        assertFalse(ToggleCheck.confirms("enable night light", wasOn = false, isOn = true, rowText = "Light theme"))
    }
}
