package app.maya.flow

import app.maya.contracts.DenyReason
import app.maya.contracts.FailReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Flow phrase arguments are human-facing words, never raw identifiers or enum names. */
class FlowLabelsTest {
    @Test
    fun humanizeTurnsIdsIntoSentencesWithoutUnderscores() {
        assertEquals("tap send", FlowLabels.humanize("tap_send"))
        assertEquals("play media", FlowLabels.humanize("play_media"))
        assertEquals("unknown state", FlowLabels.humanize("UNKNOWN_STATE"))
        assertEquals("open link", FlowLabels.humanize("open-link"))
    }

    @Test
    fun humanizeKeepsNonBlankWordsSeparated() {
        assertEquals("a b", FlowLabels.humanize("  a__b  "))
    }

    @Test
    fun everyFailureReasonHasPlainWords() {
        for (reason in FailReason.values()) {
            val text = FlowLabels.failReason(reason)
            assertTrue(text.isNotBlank())
            assertTrue(text == text.lowercase())
        }
    }

    @Test
    fun everyDenialReasonHasPlainWords() {
        for (reason in DenyReason.values()) {
            val text = FlowLabels.denyReason(reason)
            assertTrue(text.isNotBlank())
            assertTrue(text == text.lowercase())
        }
    }
}
