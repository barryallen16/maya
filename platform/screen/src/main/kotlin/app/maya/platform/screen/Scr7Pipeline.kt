package app.maya.platform.screen

import app.maya.contracts.ScreenSnapshot
import app.maya.screen.snapshot.HintAsText
import app.maya.screen.snapshot.SnapshotNormaliser
import app.maya.screen.state.FingerprintHasher

/**
 * SCR7 snapshot helpers applied before any consumer. Base design §5.1: text normalisation, then
 * hint-as-text moves into `hint` with `text` left empty, then the structural fingerprint is
 * recomputed from the normalised viewIds and descriptions.
 */
object Scr7Pipeline {
    fun apply(snapshot: ScreenSnapshot, activityHint: String? = snapshot.fingerprint.activityHint): ScreenSnapshot {
        val normalised = HintAsText.apply(SnapshotNormaliser.normaliseSnapshot(snapshot))
        return normalised.copy(fingerprint = FingerprintHasher.fingerprint(normalised, activityHint))
    }
}
