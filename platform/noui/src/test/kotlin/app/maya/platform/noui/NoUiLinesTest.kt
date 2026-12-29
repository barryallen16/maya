package app.maya.platform.noui

import app.maya.contracts.Evidence
import app.maya.contracts.FailReason
import app.maya.contracts.LineArg
import app.maya.orchestrator.router.NoUiResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoUiLinesTest {
    @Test
    fun verifiedCarriesClosedApiReadbackEvidenceAndTheGivenLine() {
        val result = verified(NoUiEvidence.TORCH, namedLine(NoUiLines.TORCH_ON, "torch"))
        assertTrue(result is NoUiResult.Verified)
        val ok = result as NoUiResult.Verified
        assertEquals(Evidence.ApiReadback("noui.media.torch"), ok.evidence)
        assertEquals(NoUiLines.TORCH_ON, ok.line.id)
        assertTrue(ok.readValues.isEmpty())
    }

    @Test
    fun namedLineUsesTheSingleNameArgument() {
        val line = namedLine(NoUiLines.APP_OPENED, "WhatsApp")
        assertEquals(NoUiLines.APP_OPENED, line.id)
        assertEquals(mapOf("Name" to LineArg.Name("WhatsApp")), line.args)
    }

    @Test
    fun failedIsHonestAndRestoresTheScreenFlag() {
        val result = failed(FailReason.TARGET_NOT_FOUND, "the app is not installed")
        assertTrue(result is NoUiResult.Failed)
        val f = result as NoUiResult.Failed
        assertEquals(FailReason.TARGET_NOT_FOUND, f.reason)
        assertTrue(f.screenRestored)
        assertEquals(NoUiLines.FAILED, f.line.id)
        assertEquals("the app is not installed", (f.line.args["Name"] as LineArg.Name).s)
    }

    @Test
    fun evidenceKindsAreDistinctClosedIds() {
        val kinds = listOf(
            NoUiEvidence.APP_LAUNCH, NoUiEvidence.ALARM, NoUiEvidence.TIMER,
            NoUiEvidence.SETTINGS_PAGE, NoUiEvidence.TORCH,
        )
        assertEquals(kinds.size, kinds.toSet().size)
        assertTrue(kinds.all { it.startsWith("noui.") })
    }
}
