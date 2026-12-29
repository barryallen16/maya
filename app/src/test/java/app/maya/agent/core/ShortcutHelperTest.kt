package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutHelperTest {
    @Test
    fun parsesMultipleShortcutsAndSkipsDisabled() {
        val xml = """
            <shortcuts xmlns:android="http://schemas.android.com/apk/res/android">
                <shortcut
                    android:shortcutId="new_note"
                    android:enabled="true"
                    android:shortcutShortLabel="New note" />
                <shortcut
                    android:shortcutId="disabled_item"
                    android:enabled="false"
                    android:shortcutShortLabel="Disabled" />
                <shortcut
                    android:shortcutId="long_only"
                    android:shortcutLongLabel="Open camera mode" />
            </shortcuts>
        """.trimIndent()

        val parsed = ShortcutHelper.parseShortcutsXml("com.example.notes", xml)

        assertEquals(2, parsed.size)
        assertEquals(ShortcutBinding("com.example.notes", "new_note", "New note", null), parsed[0])
        assertEquals(ShortcutBinding("com.example.notes", "long_only", "Open camera mode", null), parsed[1])
    }

    @Test
    fun parsesCapabilityBindingForCreateMessage() {
        val xml = """
            <shortcuts xmlns:android="http://schemas.android.com/apk/res/android">
                <shortcut
                    android:shortcutId="compose"
                    android:shortcutShortLabel="Send message">
                    <capability-binding android:key="actions.intent.CREATE_MESSAGE" />
                </shortcut>
            </shortcuts>
        """.trimIndent()

        val parsed = ShortcutHelper.parseShortcutsXml("com.example.chat", xml)

        assertEquals(1, parsed.size)
        assertEquals("compose", parsed[0].shortcutId)
        assertEquals("Send message", parsed[0].label)
        assertEquals("actions.intent.CREATE_MESSAGE", parsed[0].capabilityKey)
    }

    @Test
    fun parsesNoNamespaceChromeStyleAttributes() {
        val xml = """
            <shortcuts>
                <shortcut
                    shortcutId="new-tab-shortcut"
                    shortcutShortLabel="New tab">
                    <capability-binding key="actions.intent.OPEN_APP_FEATURE" />
                </shortcut>
                <shortcut
                    shortcutId="incognito"
                    enabled="true"
                    shortcutLongLabel="New Incognito tab" />
            </shortcuts>
        """.trimIndent()

        val parsed = ShortcutHelper.parseShortcutsXml("com.android.chrome", xml)

        assertEquals(2, parsed.size)
        assertEquals("new-tab-shortcut", parsed[0].shortcutId)
        assertEquals("New tab", parsed[0].label)
        assertEquals("actions.intent.OPEN_APP_FEATURE", parsed[0].capabilityKey)
        assertEquals("incognito", parsed[1].shortcutId)
        assertEquals("New Incognito tab", parsed[1].label)
        assertNull(parsed[1].capabilityKey)
    }

    @Test
    fun returnsEmptyListForBlankOrInvalidXml() {
        assertTrue(ShortcutHelper.parseShortcutsXml("com.example.app", "").isEmpty())
        assertTrue(ShortcutHelper.parseShortcutsXml("com.example.app", "<broken").isEmpty())
    }
}
