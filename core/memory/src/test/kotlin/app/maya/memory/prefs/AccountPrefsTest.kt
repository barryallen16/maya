package app.maya.memory.prefs

import app.maya.contracts.AccountPrefsData
import app.maya.contracts.Lang
import app.maya.contracts.MessageChannel
import app.maya.contracts.SimChoice
import app.maya.contracts.TwinChoice
import app.maya.contracts.WakeMode
import app.maya.memory.Tests.FakeStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountPrefsTest {
    private val store = FakeStore()

    @Test
    fun defaultsComeFromTheContractsDataClass() {
        val prefs = AccountPrefs(store)
        assertEquals(AccountPrefsData(), prefs.get())
    }

    @Test
    fun readIsAskedOnceThenServedFromMemory() {
        val prefs = AccountPrefs(store)
        prefs.get()
        assertEquals(1, store.gets)
        prefs.get()
        prefs.get()
        assertEquals(1, store.gets)
    }

    @Test
    fun updateIsAtomicAndPersistsTheNewValue() {
        val prefs = AccountPrefs(store)
        prefs.update { it.copy(whatsappAccount = TwinChoice.MAIN, wakeMode = WakeMode.ON) }
        assertEquals(TwinChoice.MAIN, prefs.get().whatsappAccount)
        assertEquals(WakeMode.ON, prefs.get().wakeMode)
        assertEquals(TwinChoice.MAIN, AccountPrefs(store).get().whatsappAccount)
    }

    @Test
    fun defaultsSurviveAFullFieldRoundTrip() {
        val prefs = AccountPrefs(store)
        prefs.update {
            it.copy(
                whatsappAccount = TwinChoice.CLONE,
                defaultSim = SimChoice("sim-1"),
                clockPackage = "com.example.clock",
                ridePayment = "UPI",
                rideSavedPickup = "Home gate",
                savedHome = "12 Tutorial Street",
                savedWork = "Office",
                messageChannelByContact = mapOf(7L to MessageChannel.SMS),
                languages = setOf(Lang.TA, Lang.EN),
                wakeMode = WakeMode.ON,
                caregivers = listOf(11L, 12L),
                pasteOptIn = true,
                instagramAccount = "acct-x",
            )
        }
        val reloaded = AccountPrefs(store).get()
        assertEquals(prefs.get(), reloaded)
        assertEquals(AccountPrefsData(), AccountPrefsCodec.decode(AccountPrefsCodec.encode(AccountPrefsData())))
    }

    @Test
    fun theBlobIsStoredUnderAContentHashKey() {
        val prefs = AccountPrefs(store)
        prefs.update { it.copy(ridePayment = "UPI") }
        val index = store.get("prefs.index")
        assertTrue(index != null && index.length == 64)
        assertTrue(store.get("prefs." + index) != null)
    }
}
