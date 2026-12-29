package app.maya.platform.screen

import app.maya.contracts.ScreenSnapshot
import app.maya.screen.snapshot.HintAsText
import app.maya.screen.snapshot.SnapshotNormaliser
import app.maya.screen.state.FingerprintHasher

object Scr7Pipeline {
    fun apply(snapshot: ScreenSnapshot, activityHint: String? = snapshot.fingerprint.activityHint): ScreenSnapshot {
        val normalised = HintAsText.apply(SnapshotNormaliser.normaliseSnapshot(snapshot))
        return normalised.copy(fingerprint = FingerprintHasher.fingerprint(normalised, activityHint))
    }
}
