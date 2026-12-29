package app.maya.testkit

import app.maya.contracts.Earcon
import app.maya.contracts.Lang
import app.maya.contracts.LineSpec
import app.maya.contracts.PlaybackLease
import app.maya.contracts.SpeakResult
import app.maya.contracts.Speaker
import app.maya.contracts.TurnCtx

/** Records spoken lines, earcons and precache calls; returns queued [SpeakResult]s in order, else [defaultResult]. */
class FakeSpeaker(var defaultResult: SpeakResult = SpeakResult.Done) : Speaker {
    private val queue = ArrayDeque<SpeakResult>()
    private val lock = Any()
    private val spoken = mutableListOf<SpokenLine>()
    private val earconOrder = mutableListOf<Earcon>()
    private val precached = mutableListOf<LineSpec>()

    /** One spoken line: the [LineSpec] and the [Lang] it was spoken in. */
    data class SpokenLine(val line: LineSpec, val lang: Lang)

    fun enqueue(result: SpeakResult) {
        synchronized(lock) { queue += result }
    }

    override fun say(line: LineSpec, lang: Lang, lease: PlaybackLease, ctx: TurnCtx): SpeakResult =
        synchronized(lock) {
            spoken += SpokenLine(line, lang)
            queue.removeFirstOrNull() ?: defaultResult
        }

    override fun earcon(e: Earcon, lease: PlaybackLease) {
        synchronized(lock) { earconOrder += e }
    }

    override fun precache(lines: List<LineSpec>) {
        synchronized(lock) { precached += lines }
    }

    fun spokenLines(): List<SpokenLine> = synchronized(lock) { spoken.toList() }

    fun earcons(): List<Earcon> = synchronized(lock) { earconOrder.toList() }

    fun precachedLines(): List<LineSpec> = synchronized(lock) { precached.toList() }
}
