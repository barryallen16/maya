package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemNoUiActionsTest {
    @Test
    fun constantsMatchCompatValues() {
        assertEquals(21, SystemNoUiActions.GLOBAL_ACTION_MENU_COMPAT)
        assertEquals(22, SystemNoUiActions.GLOBAL_ACTION_MEDIA_PLAY_PAUSE_COMPAT)
    }

    @Test
    fun apiLevelGatesMatchPlatformVersions() {
        assertFalse(SystemNoUiActions.isGlobalMediaActionSupported(31))
        assertFalse(SystemNoUiActions.isAutomaticZenRuleRequired(31))
        assertFalse(SystemNoUiActions.isAppFunctionsSupported(31))

        assertTrue(SystemNoUiActions.isGlobalMediaActionSupported(35))
        assertTrue(SystemNoUiActions.isAutomaticZenRuleRequired(35))
        assertFalse(SystemNoUiActions.isAppFunctionsSupported(35))

        assertTrue(SystemNoUiActions.isAppFunctionsSupported(36))
    }
}
