package app.maya.agent.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.view.accessibility.AccessibilityNodeInfo
import app.maya.agent.MainActivity
import app.maya.agent.core.ContactEntry
import app.maya.agent.core.ContactMatch
import app.maya.agent.core.ContactMatcher
import app.maya.agent.core.ContactResolution
import app.maya.agent.core.ContactResolver
import app.maya.agent.core.DirectCommand
import app.maya.agent.core.FactCommand
import app.maya.agent.core.PersonalFacts
import app.maya.agent.core.LoopResult
import app.maya.agent.core.SafetyGate
import app.maya.agent.core.SensitiveApps
import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.voice.AudioIO
import java.io.File

internal fun MayaService.readTrustedContacts(): Set<String> {
    val prefs = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
    return prefs.getString(MainActivity.KEY_TRUSTED_CONTACTS, "")
        .orEmpty()
        .split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()
}

internal fun MayaService.buildSttKeyterms(savedContacts: Set<String>): List<String> {
    val contacts = loadContacts()
    val starred = contacts.filter { it.starred }.map { it.name }
    val frequent = contacts
        .filter { !it.starred && it.timesContacted > 0 }
        .sortedByDescending { it.timesContacted }
        .map { it.name }
    val people = recentPeople() + starred + savedContacts + frequent
    val names = people.map { spokenName(it) }.filter { it.length in 2..40 }
    return (STT_KEYTERMS + names).distinctBy { it.lowercase() }.take(50)
}

internal fun MayaService.recentPeople(): List<String> {
    val raw = getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_RECENT_PEOPLE, "").orEmpty()
    return raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
}

internal fun MayaService.rememberPerson(name: String) {
    val clean = spokenName(name)
    if (clean.none { it.isLetter() }) return
    val list = (listOf(clean) + recentPeople().filterNot { it.equals(clean, ignoreCase = true) }).take(MAX_RECENT_PEOPLE)
    getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).edit()
        .putString(KEY_RECENT_PEOPLE, list.joinToString("\n")).apply()
}

internal fun MayaService.readDeviceContacts(): List<String> {
    if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
        return emptyList()
    }
    val now = System.currentTimeMillis()
    if (cachedDeviceContacts.isNotEmpty() && now - deviceContactsCachedAtMs < DEVICE_NAMES_TTL_MS) {
        return cachedDeviceContacts
    }
    val names = LinkedHashSet<String>()
    runCatching {
        contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
            "${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} IS NOT NULL AND ${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} != ''",
            null,
            "${ContactsContract.Contacts.STARRED} DESC, ${ContactsContract.Contacts.DISPLAY_NAME_PRIMARY} ASC",
        )?.use { cursor ->
            val idx = cursor.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
            if (idx >= 0) {
                while (cursor.moveToNext() && names.size < MAX_DEVICE_CONTACTS) {
                    val name = cursor.getString(idx)?.trim().orEmpty()
                    if (name.length in 2..64) names.add(name)
                }
            }
        }
    }
    val list = names.toList()
    cachedDeviceContacts = list
    cachedContactIndex = null
    deviceContactsCachedAtMs = now
    return list
}

internal fun MayaService.readContactIndex(savedContacts: Set<String>, deviceContacts: List<String>): ContactMatcher.ContactIndex {
    val savedKey = savedContacts.sortedBy { it.lowercase() }.joinToString("|")
    val existing = cachedContactIndex
    if (existing != null && cachedIndexSavedKey == savedKey) return existing
    val built = ContactMatcher.buildIndex(savedContacts.toList() + deviceContacts)
    cachedContactIndex = built
    cachedIndexSavedKey = savedKey
    return built
}

internal fun MayaService.readExtraSensitiveApps(): Set<String> =
    SensitiveApps.parseExtra(
        getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(MainActivity.KEY_EXTRA_SENSITIVE_APPS, "").orEmpty(),
    )

internal fun MayaService.readMemory(name: String): String? =
    runCatching { File(filesDir, name).takeIf { it.exists() }?.readText() }.getOrNull()

internal fun MayaService.writeMemory(name: String, text: String) {
    runCatching { File(filesDir, name).writeText(text) }.onFailure { RawLog.log("memory", "write_failed type=${it.javaClass.simpleName}") }
}

internal fun MayaService.memoryContext(): String = synchronized(personalFacts) { personalFacts.fingerprint() }

internal fun MayaService.runFactCommand(cmd: FactCommand, client: SarvamClient, apiKey: String, overlayCtrl: OverlayController?): LoopResult {
    if (cmd is FactCommand.ForgetAll && !askYesNo("எல்லாத்தையும் மறக்கட்டுமா?", client, apiKey, overlayCtrl)) {
        speakBlocking(apiKey, "சரி, cancel பண்ணிட்டேன்.", cacheKey = "cancelled")
        return LoopResult("denied", 0, "Cancelled")
    }
    val changed = synchronized(personalFacts) {
        personalFacts.apply(cmd).also { if (it) writeMemory(FACTS_FILE, personalFacts.toJson()) }
    }
    if (cmd is FactCommand.ForgetAll) synchronized(planCache) { planCache.clear(); writeMemory(PLAN_CACHE_FILE, planCache.toJson()) }
    RawLog.log("facts", "cmd=${cmd.javaClass.simpleName} changed=$changed")
    speakBlocking(apiKey, PersonalFacts.reply(cmd, changed))
    return LoopResult("done", if (changed) 1 else 0, if (changed) "Remembered" else "Nothing saved")
}

internal fun MayaService.hasContactsPermission(): Boolean =
    checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

internal fun MayaService.loadContacts(): List<ContactEntry> {
    contactsCache?.let { (at, list) -> if (System.currentTimeMillis() - at < CONTACTS_TTL_MS) return list }
    if (!hasContactsPermission()) return emptyList()
    val start = System.currentTimeMillis()
    val merged = LinkedHashMap<String, ContactEntry>()
    runCatching {
        val phone = ContactsContract.CommonDataKinds.Phone::class.java.simpleName
        contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.STARRED,
                ContactsContract.CommonDataKinds.Phone.TIMES_CONTACTED,
                ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.RawContacts.ACCOUNT_TYPE,
            ),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext() && merged.size < MAX_DEVICE_CONTACTS) {
                val name = c.getString(0).orEmpty().trim()
                val number = c.getString(1).orEmpty().trim()
                if (name.isBlank() || number.isBlank()) continue
                val digits = number.filter { it.isDigit() }.takeLast(10)
                if (digits.length < 3) continue
                val key = name.lowercase() + "|" + digits
                val row = ContactEntry(
                    name = name,
                    number = number,
                    starred = c.getInt(2) == 1,
                    timesContacted = c.getInt(3),
                    primary = c.getInt(4) == 1,
                    onWhatsApp = c.getString(6)?.startsWith(WHATSAPP_PKG) == true,
                    mobile = c.getInt(5) == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
                )
                val prev = merged[key]
                merged[key] = if (prev == null) row else prev.copy(
                    starred = prev.starred || row.starred,
                    timesContacted = maxOf(prev.timesContacted, row.timesContacted),
                    primary = prev.primary || row.primary,
                    onWhatsApp = prev.onWhatsApp || row.onWhatsApp,
                    mobile = prev.mobile || row.mobile,
                )
            }
        }
        phone
    }.onFailure { RawLog.log("contacts", "error type=${it.javaClass.simpleName}") }
    val out = merged.values.toList()
    RawLog.log("contacts", "loaded numbers=${out.size} ms=${System.currentTimeMillis() - start}")
    contactsCache = System.currentTimeMillis() to out
    return out
}

internal fun formatCallConfirmPrompt(
    candidate: ContactMatch,
    candidates: List<ContactMatch>,
    spoken: (String) -> String,
): String {
    val label = spoken(candidate.contact.name)
    val duplicateName = candidates.count { spoken(it.contact.name).equals(label, ignoreCase = true) } > 1
    val tail = candidate.contact.number.filter(Char::isDigit).takeLast(4)
    return if (duplicateName && tail.isNotEmpty()) {
        "$label ($tail)-க்கு call பண்ணட்டுமா?"
    } else {
        "$label-க்கு call பண்ணட்டுமா?"
    }
}

internal fun MayaService.executeDirect(
    cmd: DirectCommand,
    client: SarvamClient,
    apiKey: String,
    overlayCtrl: OverlayController?,
): LoopResult? {
    if (cmd !is DirectCommand.Call) return null
    val dictated = cmd.number
    if (dictated != null) {
        if (cmd.whatsapp) return null
        val contacts = if (hasContactsPermission()) loadContacts() else emptyList()
        val matches = ContactResolver.matchByNumber(dictated, contacts, preferredName = cmd.name)
        if (matches.size > 1) {
            val candidates = matches.take(3).map { ContactMatch(it, 1.0) }
            RawLog.log("direct", "call dictated=true matched=${matches.size} ambiguous=true")
            val chosen = pickContactByVoice(candidates, client, apiKey, overlayCtrl) { m ->
                formatCallConfirmPrompt(m, candidates, ::spokenName)
            }
            if (chosen == null) {
                speakBlocking(apiKey, "சரி, cancel பண்ணிட்டேன்.", cacheKey = "cancelled")
                return LoopResult("denied", 0, "Call cancelled")
            }
            if (stopped.get()) return LoopResult("stopped", 0, "Stopped")
            return placeCall(chosen.contact)
        }
        val matchByNumber = matches.firstOrNull()
        val target = matchByNumber ?: ContactEntry(name = cmd.name.ifBlank { dictated }, number = dictated)
        val tail = target.number.filter(Char::isDigit).takeLast(4)
        val prompt = if (matchByNumber != null) {
            "${spokenName(target.name)} ($tail)-க்கு call பண்ணட்டுமா?"
        } else {
            "$dictated number-க்கு call பண்ணட்டுமா?"
        }
        RawLog.log("direct", "call dictated=true matched=${matchByNumber != null} tail=${tail.takeLast(2)}")
        if (!askYesNo(prompt, client, apiKey, overlayCtrl)) {
            speakBlocking(apiKey, "சரி, cancel பண்ணிட்டேன்.", cacheKey = "cancelled")
            return LoopResult("denied", 0, "Call cancelled")
        }
        if (stopped.get()) return LoopResult("stopped", 0, "Stopped")
        return placeCall(target)
    }
    if (!hasContactsPermission()) {
        RawLog.log("direct", "call blocked reason=contacts_permission_off")
        speakBlocking(apiKey, app.maya.agent.core.Planner.contactsPermissionPrompt(turnLanguage))
        return LoopResult("denied", 0, "Contacts permission required")
    }
    val contacts = loadContacts()
    if (contacts.isEmpty()) return null
    val resolveStart = System.currentTimeMillis()
    val resolution = ContactResolver.resolve(cmd.name, contacts)
    RawLog.log("direct", "call nameChars=${cmd.name.length} result=${describeResolution(resolution)} ms=${System.currentTimeMillis() - resolveStart}")
    if (resolution is ContactResolution.NotFound) {
        return null
    }
    if (cmd.whatsapp) return null
    val candidates = when (resolution) {
        is ContactResolution.Found -> listOf(resolution.match) + resolution.alternatives
        is ContactResolution.Ambiguous -> resolution.candidates
        is ContactResolution.NotFound -> return null
    }
    val chosen = pickContactByVoice(candidates, client, apiKey, overlayCtrl) { m ->
        formatCallConfirmPrompt(m, candidates, ::spokenName)
    }
    if (chosen == null) {
        speakBlocking(apiKey, "சரி, cancel பண்ணிட்டேன்.", cacheKey = "cancelled")
        return LoopResult("denied", 0, "Call cancelled")
    }
    if (stopped.get()) return LoopResult("stopped", 0, "Stopped")
    return placeCall(chosen.contact)
}

internal fun MayaService.describeResolution(r: ContactResolution): String = when (r) {
    is ContactResolution.NotFound -> "none"
    is ContactResolution.Ambiguous -> "ambiguous:" + r.candidates.joinToString(",") { "%.2f".format(it.score) }
    is ContactResolution.Found -> (listOf(r.match) + r.alternatives).joinToString(",") { "%.2f".format(it.score) }
}

internal fun MayaService.pickContactByVoice(
    candidates: List<ContactMatch>,
    client: SarvamClient,
    apiKey: String,
    overlayCtrl: OverlayController?,
    question: (ContactMatch) -> String,
): ContactMatch? {
    for (candidate in candidates) {
        if (stopped.get()) return null
        if (askYesNo(question(candidate), client, apiKey, overlayCtrl)) return candidate
    }
    return null
}

internal fun MayaService.verify(action: String, vararg fields: Pair<String, Any?>) {
    val detail = fields.joinToString(" ") { (k, v) -> "$k=$v" }
    RawLog.log("verify", "action=$action dry=$debugDryRun $detail".trim())
}

internal fun MayaService.tag(text: String): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(text.trim().toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }.take(10)
}

internal fun MayaService.spokenName(saved: String): String {
    return saved.replace(Regex("[^\\p{L}\\p{N} .]"), " ").replace(Regex("\\s+"), " ").trim().ifEmpty { saved }
}

internal fun MayaService.placeCall(contact: ContactEntry): LoopResult {
    verify("call", "target" to tag(contact.name), "tail" to contact.number.filter { it.isDigit() }.takeLast(2))
    if (debugDryRun) {
        RawLog.log("direct", "DRYRUN call nameChars=${contact.name.length}")
        return LoopResult("done", 1, "Calling ${spokenName(contact.name)} (dry run)")
    }
    val uri = android.net.Uri.parse("tel:" + contact.number.filter { it.isDigit() || it == '+' })
    val canCall = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    val intent = Intent(if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val habit = memoryStore.getContactHabit(contact.name)
    if (habit != null) RawLog.log("mem_habit", "hit=$habit")
    startActivity(intent)
    audioIO.releaseBtMic(this)
    wakeDetector?.pause()
    activeStreamStt?.close()
    stopMicForeground()
    rememberPerson(contact.name)
    RawLog.log("direct", "call placed direct=$canCall micReleased=true")
    return LoopResult("done", 1, if (canCall) "Calling ${spokenName(contact.name)}" else "Opened dialer for ${spokenName(contact.name)}")
}

internal fun isExactWhatsAppChooserLabel(label: String?): Boolean =
    label?.trim()?.equals("WhatsApp", ignoreCase = true) == true

internal fun MayaService.pickExactWhatsAppFromChooser(root: AccessibilityNodeInfo): Boolean {
    val matches = root.findAccessibilityNodeInfosByText("WhatsApp").orEmpty()
    for (node in matches) {
        val label = node.text?.toString()
        val desc = node.contentDescription?.toString()
        if (!isExactWhatsAppChooserLabel(label) && !isExactWhatsAppChooserLabel(desc)) continue
        var target: AccessibilityNodeInfo? = node
        var depth = 0
        while (target != null && !target.isClickable && depth < 4) {
            target = target.parent
            depth++
        }
        if (target != null && target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            RawLog.log("direct", "whatsapp_chooser picked=WhatsApp")
            return true
        }
    }
    return false
}

internal fun MayaService.sendWhatsApp(number: String, body: String, name: String, apiKey: String): LoopResult {
    verify("whatsapp_send", "target" to tag(name), "tail" to number.takeLast(2), "text" to tag(body), "textChars" to body.length)
    if (debugDryRun) {
        RawLog.log("direct", "DRYRUN whatsapp bodyChars=${body.length}")
        return LoopResult("done", 1, "Message sent to ${spokenName(name)} (dry run)")
    }
    val uri = android.net.Uri.parse("https://api.whatsapp.com/send?phone=$number&text=" + android.net.Uri.encode(body))
    startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(WHATSAPP_PKG).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    val deadline = System.currentTimeMillis() + 7_000L
    var lastPkg = ""
    var sawSend = false
    var sawEntry = false
    var entryBlank = false
    var clickFailed = false
    while (System.currentTimeMillis() < deadline && !stopped.get()) {
        Thread.sleep(150L)
        val root = rootInActiveWindow ?: continue
        lastPkg = root.packageName?.toString().orEmpty()
        if (lastPkg == "android") {
            if (pickExactWhatsAppFromChooser(root)) Thread.sleep(300L)
            continue
        }
        if (lastPkg != WHATSAPP_PKG) continue
        val send = root.findAccessibilityNodeInfosByViewId("$WHATSAPP_PKG:id/send").firstOrNull { it.isVisibleToUser } ?: continue
        sawSend = true
        val header = root.findAccessibilityNodeInfosByViewId("$WHATSAPP_PKG:id/conversation_contact_name")
            .firstOrNull { !it.text.isNullOrBlank() }?.text?.toString()?.trim().orEmpty()
        if (header.isEmpty() || !SafetyGate.matchesExpectedRecipient(header, name)) {
            val reason = if (header.isEmpty()) "empty_header" else "wrong_header"
            RawLog.log("direct", "whatsapp_blocked reason=$reason header=${tag(header)} expected=${tag(name)}")
            speakBlocking(apiKey, "தப்பான chat open ஆகி இருக்கு, send பண்ணல.", fallbackTone = AudioIO.Tone.ERROR)
            return LoopResult("execute_failed", 1, "Wrong WhatsApp chat open")
        }
        val entry = root.findAccessibilityNodeInfosByViewId("$WHATSAPP_PKG:id/entry").firstOrNull()
        sawEntry = entry != null
        if (entry == null || entry.text.isNullOrBlank()) {
            entryBlank = entry != null
            continue
        }
        entryBlank = false
        if (!send.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            clickFailed = true
            continue
        }
        Thread.sleep(450L)
        val after = rootInActiveWindow?.findAccessibilityNodeInfosByViewId("$WHATSAPP_PKG:id/entry")?.firstOrNull()
        val sent = after == null || after.text.isNullOrBlank() || after.text.toString() != body
        RawLog.log("direct", "whatsapp send tapped sent=$sent")
        if (sent) {
            rememberPerson(name)
            memoryStore.markCompanionMessaged(name)
            val remaining = memoryStore.getUnmessagedCompanions()
                .filterNot { it.equals(name, ignoreCase = true) }
            if (remaining.isNotEmpty()) {
                val nextFriend = remaining.first()
                val prompt = if (turnLanguage == app.maya.agent.core.ReplyLanguages.ENGLISH) {
                    "Message sent. What about $nextFriend? Should I message them too?"
                } else {
                    "Message அனுப்பியாச்சு. $nextFriend-க்கு message அனுப்பணுமா?"
                }
                flowState = app.maya.agent.core.FlowState.ClarifyingPlan(
                    question = nextFriend,
                    originalUtterance = "message $nextFriend",
                )
                speakBlocking(apiKey, prompt, localize = false)
                return LoopResult("ask", 1, "Ask about $nextFriend")
            }
            speakBlocking(apiKey, "Message அனுப்பியாச்சு.", cacheKey = "msg_sent")
            return LoopResult("done", 1, "Message sent")
        }
    }
    RawLog.log("direct", "whatsapp_timeout lastPkg=$lastPkg sawSend=$sawSend sawEntry=$sawEntry entryBlank=$entryBlank clickFailed=$clickFailed stopped=${stopped.get()}")
    return LoopResult("execute_failed", 1, "Could not send on WhatsApp")
}
