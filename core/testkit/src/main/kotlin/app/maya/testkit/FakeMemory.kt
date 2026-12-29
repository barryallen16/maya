package app.maya.testkit

import app.maya.contracts.AccountPrefsData
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.LabelledIntent
import app.maya.contracts.MemoryKey
import app.maya.contracts.MemoryPort
import app.maya.contracts.Outcome
import app.maya.contracts.PlanCachePort
import app.maya.contracts.Utterance

class FakeAccountPrefsPort(initial: AccountPrefsData = AccountPrefsData()) : AccountPrefsPort {
    var current: AccountPrefsData = initial
        private set
    var getCalls = 0
        private set
    val updates = mutableListOf<AccountPrefsData>()

    override fun get(): AccountPrefsData {
        getCalls++
        return current
    }

    override fun update(f: (AccountPrefsData) -> AccountPrefsData) {
        current = f(current)
        updates += current
    }
}

class FakePlanCachePort(
    private val cached: MutableMap<String, LabelledIntent> = mutableMapOf(),
) : PlanCachePort {
    val lookupUtterances = mutableListOf<String>()
    val verified = mutableListOf<Pair<Utterance, LabelledIntent>>()
    val replayFailedKeys = mutableListOf<MemoryKey.PlanTemplate>()

    fun seed(u: Utterance, li: LabelledIntent) {
        cached[u.text] = li
    }

    override fun lookup(u: Utterance): LabelledIntent? {
        lookupUtterances += u.text
        return cached[u.text]
    }

    override fun onVerified(u: Utterance, li: LabelledIntent, o: Outcome.Verified) {
        verified += u to li
    }

    override fun onReplayFailed(key: MemoryKey.PlanTemplate) {
        replayFailedKeys += key
    }
}

class FakeMemoryPort(
    override val planCache: FakePlanCachePort = FakePlanCachePort(),
    override val prefs: FakeAccountPrefsPort = FakeAccountPrefsPort(),
    var personalFacts: List<String> = emptyList(),
) : MemoryPort {
    var factsCalls = 0
        private set

    override fun facts(): List<String> {
        factsCalls++
        return personalFacts
    }
}
