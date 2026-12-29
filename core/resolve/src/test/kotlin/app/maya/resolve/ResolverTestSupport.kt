package app.maya.resolve

import app.maya.contracts.AccountPrefsData
import app.maya.contracts.AccountPrefsPort
import app.maya.contracts.AppRef
import app.maya.contracts.AudioQuality
import app.maya.contracts.CancelToken
import app.maya.contracts.Clock
import app.maya.contracts.ContactRef
import app.maya.contracts.ContactsPort
import app.maya.contracts.DialogueState
import app.maya.contracts.IntentId
import app.maya.contracts.IntentSpec
import app.maya.contracts.LabelSource
import app.maya.contracts.LabelledIntent
import app.maya.contracts.Lang
import app.maya.contracts.PackagesPort
import app.maya.contracts.PhoneNumber
import app.maya.contracts.Route
import app.maya.contracts.Script
import app.maya.contracts.Slot
import app.maya.contracts.Span
import app.maya.contracts.TurnCtx
import app.maya.contracts.TurnId
import app.maya.contracts.UttSource
import app.maya.contracts.Utterance
import app.maya.contracts.Word

/** Mutable contact list stand-in for `ContactsPort`; [contacts] can change between calls. */
class TestContacts(var contacts: List<ContactRef> = emptyList()) : ContactsPort {
    override fun all(): List<ContactRef> = contacts
    override fun byId(id: Long): ContactRef? = contacts.firstOrNull { it.contactId == id }
}

/** Scripted package inventory and intent resolution stand-in for `PackagesPort`. */
class TestPackages(
    var launchableApps: List<AppRef> = emptyList(),
    var enabledPackages: Set<String> = launchableApps.map { it.pkg }.toSet(),
    var resolutions: List<String> = emptyList(),
) : PackagesPort {
    override fun launchable(): List<AppRef> = launchableApps
    override fun isEnabled(pkg: String): Boolean = pkg in enabledPackages
    override fun resolves(i: IntentSpec): List<String> = resolutions
}

/** In-memory account prefs stand-in for `AccountPrefsPort`. */
class TestPrefs(var data: AccountPrefsData = AccountPrefsData()) : AccountPrefsPort {
    override fun get(): AccountPrefsData = data
    override fun update(f: (AccountPrefsData) -> AccountPrefsData) {
        data = f(data)
    }
}

/** Deterministic turn context: fixed clock, never-cancelled token. */
object TestTurn {
    fun ctx(nowMs: Long = 0L): TurnCtx = TurnCtx(
        turnId = TurnId(1),
        epoch = 1,
        cancel = object : CancelToken {
            override val isCancelled: Boolean get() = false
            override fun throwIfCancelled() = Unit
        },
        clock = object : Clock {
            override fun nowMs(): Long = nowMs
            override fun elapsedMs(): Long = 0L
        },
    )
}

object TestBuild {
    val SYNTHETIC_A = ContactRef(1L, "Amma", PhoneNumber("+919000000004"), true)
    val SYNTHETIC_B = ContactRef(2L, "Appa", PhoneNumber("+919000000005"), true)

    fun contact(id: Long, name: String, number: String, hasWhatsApp: Boolean = true): ContactRef =
        ContactRef(id, name, PhoneNumber(number), hasWhatsApp)

    fun utterance(text: String, lang: Lang = Lang.EN): Utterance = Utterance(
        text = text,
        words = text.split(" ").mapNotNull { w ->
            val s = text.indexOf(w)
            if (s < 0) null else Word(w, 0, 100, s, s + w.length)
        },
        script = Script.LATIN,
        lang = lang,
        sttLangTag = lang.name.lowercase(),
        quality = AudioQuality(-40f, 500, false, Route.PHONE_MIC),
        source = UttSource.TYPED_DEBUG,
    )

    fun label(
        intent: IntentId,
        spans: Map<Slot, Span>,
        namedEntities: Map<Slot, String> = emptyMap(),
        text: String = "",
    ): LabelledIntent = LabelledIntent(
        intent = intent,
        negated = false,
        spans = spans,
        contentMode = app.maya.contracts.ContentMode.NONE,
        rephrase = null,
        namedEntities = namedEntities,
        source = LabelSource.RULE,
        confidence = 1f,
        order = 0,
    )

    fun dialogue(lang: Lang = Lang.EN): DialogueState = DialogueState(
        turnId = TurnId(1),
        epoch = 1,
        lang = lang,
        queue = emptyList(),
        partial = null,
        flowCursor = null,
        filled = emptyMap(),
        pending = null,
        lastOutcome = null,
        clarifyBudget = 2,
        lastUtteranceText = null,
    )

    /** Span of the first occurrence of [word] inside [text]. */
    fun spanOf(text: String, word: String): Span {
        val start = text.indexOf(word)
        require(start >= 0) { "word not in text" }
        return Span(start, start + word.length)
    }
}
