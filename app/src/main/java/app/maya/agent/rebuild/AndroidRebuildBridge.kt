package app.maya.agent.rebuild

import android.Manifest
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import app.maya.agent.BuildConfig
import app.maya.agent.voice.AudioIO
import app.maya.agent.core.CallControl
import app.maya.agent.core.CallPhase as LegacyCallPhase
import app.maya.agent.core.ConfirmOutcome
import app.maya.agent.core.ContactEntry
import app.maya.agent.core.PlanStep
import app.maya.agent.core.QuickCommand
import app.maya.agent.sarvam.SarvamClient
import app.maya.agent.service.MayaService
import app.maya.agent.service.Turn
import app.maya.agent.service.TurnContext
import app.maya.agent.service.audioMode
import app.maya.agent.service.executeQuickIntent
import app.maya.agent.service.loadContacts
import app.maya.agent.service.performDeviceStep
import app.maya.agent.service.runConfirmInteraction
import app.maya.agent.service.speakBlocking
import app.maya.contracts.AppRef
import app.maya.contracts.CallPhase
import app.maya.contracts.ConfirmPort
import app.maya.contracts.ConfirmResult
import app.maya.contracts.ConfirmSpec
import app.maya.contracts.ContactsPort
import app.maya.contracts.ContactRef
import app.maya.contracts.DeviceEnv
import app.maya.contracts.Grant
import app.maya.contracts.IntentSpec
import app.maya.contracts.Lang
import app.maya.contracts.PackagesPort
import app.maya.contracts.TurnCtx
import app.maya.contracts.UttSource
import app.maya.policy.registry.CapabilityRegistry
import app.maya.resolve.misc.PhoneNumbers
import app.maya.speech.PhraseTable

/**
 * Android bridge of the debug rebuild path: builds the pure [RebuildTurnEngine] and adapts the
 * legacy `MayaService` helpers as its ports/legs. Only ever constructed when `BuildConfig.DEBUG`
 * is true; release builds never touch it.
 */
internal class AndroidRebuildBridge(
    private val service: MayaService,
    private val debug: Boolean = BuildConfig.DEBUG,
) {
    private var apiKey: String = ""
    private var client: SarvamClient? = null
    private var wantsSpeech: Boolean = false
    private var overlayCtrl: app.maya.agent.service.OverlayController? = null
    private var savedContacts: Set<String> = emptySet()

    private val phraseTable: PhraseTable by lazy { PhraseTable.load() }
    private val packages: PackagesPort = LegacyPackagesPort(service)
    private val contacts: ContactsPort = LegacyContactsPort(service)
    private val prefs: InMemoryAccountPrefs = InMemoryAccountPrefs()

    private val confirmPort: ConfirmPort = object : ConfirmPort {
        override fun confirm(spec: ConfirmSpec, lang: Lang, ctx: TurnCtx): ConfirmResult {
            val overlay = overlayCtrl ?: return ConfirmResult.No
            val currentClient = client ?: return ConfirmResult.No
            val prompt = phraseTable.render(spec.line, lang).display
            val outcome = service.runConfirmInteraction(
                overlayCtrl = overlay,
                client = currentClient,
                apiKey = apiKey,
                prompt = prompt,
                allowAutoSend = false,
                allowRevise = false,
                wantsSpeech = wantsSpeech,
                savedContacts = savedContacts,
                epoch = ctx.epoch,
            )
            return when (outcome) {
                ConfirmOutcome.Approve -> ConfirmResult.Yes
                ConfirmOutcome.Deny, is ConfirmOutcome.Revise -> ConfirmResult.No
            }
        }
    }

    private val engine: RebuildTurnEngine by lazy {
        RebuildTurnEngine(
            debug = debug,
            baseRegistry = CapabilityRegistry.loadFromClasspath(),
            legs = LegacyNoUiExecutors.legs(LegacyActions(service)),
            contacts = contacts,
            packages = packages,
            prefs = prefs,
            confirm = confirmPort,
            overlay = NoOpOverlayPort,
            telemetry = NoOpTelemetry,
            phraseTable = phraseTable,
            env = { deviceEnv() },
            isCancelled = { epoch -> service.stopped.get() || !service.session.isCurrentEpoch(epoch) },
            onTrace = { trace -> service.pushModelTrace(trace) },
            speak = { tts -> service.speakBlocking(apiKey, tts, localize = false) },
        )
    }

    /** True when a rebuild question is waiting for an answer. */
    fun hasPending(): Boolean = engine.hasPending()

    /**
     * Runs one legacy turn utterance through the rebuild engine. Returns null when legacy must
     * handle it (debug off, abstain, non-allowlisted intent) with no speech or side effect.
     */
    internal fun handle(utterance: String, epoch: Long, ctx: TurnContext): Turn? {
        if (!BuildConfig.DEBUG || !debug) return null
        apiKey = ctx.apiKey
        client = ctx.client
        wantsSpeech = ctx.wantsSpeech
        overlayCtrl = ctx.overlay
        savedContacts = ctx.savedContacts
        val req = RebuildRequest(
            text = utterance,
            lang = rebuildLangFor(service.turnLanguage.code),
            epoch = epoch,
            wantsSpeech = ctx.wantsSpeech,
            canSpeak = ctx.apiKey.isNotEmpty(),
            source = if (ctx.heard) UttSource.STREAM_FINAL else UttSource.TYPED_DEBUG,
        )
        val result = engine.handle(req) ?: return null
        return RebuildHook.toLegacyTurn(result)
    }

    private fun deviceEnv(): DeviceEnv = DeviceEnv(
        online = true,
        locked = runCatching {
            service.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        }.getOrDefault(false),
        locationOn = runCatching {
            service.getSystemService(LocationManager::class.java)?.isLocationEnabled == true
        }.getOrDefault(false),
        grants = grantedPermissions(),
        callState = callPhase(),
        speakerOn = false,
        installed = packages,
    )

    /** Actual permission/capability grants, mapped conservatively: absence means not granted. */
    private fun grantedPermissions(): Set<Grant> {
        val out = LinkedHashSet<Grant>()
        fun granted(permission: String): Boolean =
            service.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        if (granted(Manifest.permission.RECORD_AUDIO)) out += Grant.RECORD_AUDIO
        if (granted(Manifest.permission.READ_CONTACTS)) out += Grant.READ_CONTACTS
        if (granted(Manifest.permission.READ_PHONE_STATE)) out += Grant.READ_PHONE_STATE
        if (granted(Manifest.permission.CALL_PHONE)) out += Grant.CALL_PHONE
        if (granted(Manifest.permission.ANSWER_PHONE_CALLS)) out += Grant.ANSWER_PHONE_CALLS
        if (granted(Manifest.permission.SEND_SMS)) out += Grant.SEND_SMS
        if (granted(Manifest.permission.POST_NOTIFICATIONS)) out += Grant.POST_NOTIFICATIONS
        if (granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            out += Grant.LOCATION
        }
        if (granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)) out += Grant.LOCATION_BACKGROUND
        if (runCatching { Settings.System.canWrite(service) }.getOrDefault(false)) out += Grant.WRITE_SETTINGS
        if (runCatching {
                service.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
            }.getOrDefault(false)) {
            out += Grant.EXACT_ALARM
        }
        if (runCatching {
                service.getSystemService(NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true
            }.getOrDefault(false)) {
            out += Grant.DND_ACCESS
        }
        // This accessibility service is connected, so its own grant is active.
        out += Grant.ACCESSIBILITY
        return out
    }

    private fun callPhase(): CallPhase = when (CallControl.phaseOf(service.audioMode())) {
        LegacyCallPhase.IDLE -> if (AudioIO.isCallActive(service)) CallPhase.OFFHOOK else CallPhase.NONE
        LegacyCallPhase.RINGING -> CallPhase.RINGING
        LegacyCallPhase.IN_CALL -> CallPhase.OFFHOOK
    }
}

/** Legacy side effects for the debug allowlist legs; returns whether the legacy call succeeded. */
private class LegacyActions(private val service: MayaService) : RebuildLegacyActions {
    override fun openApp(pkg: String): Boolean =
        service.performDeviceStep(PlanStep.OpenApp(pkg))

    override fun setAlarm(hour: Int, minute: Int): Boolean =
        service.executeQuickIntent(QuickCommand.SetAlarm(hour, minute))?.status == "done"

    override fun setAlarmIn(seconds: Int): Boolean =
        service.executeQuickIntent(QuickCommand.SetAlarmIn(seconds))?.status == "done"

    override fun setTimer(seconds: Int): Boolean =
        service.executeQuickIntent(QuickCommand.SetTimer(seconds))?.status == "done"

    override fun openSettings(page: app.maya.contracts.SettingsPage): Boolean =
        service.executeQuickIntent(
            QuickCommand.OpenSettings(settingsAction(page), "Opened ${settingsLabel(page)} settings"),
        )?.status == "done"

    override fun setTorch(on: Boolean): Boolean =
        service.performDeviceStep(PlanStep.Torch(on))
}

/** Legacy contacts (name/number/WhatsApp) mapped to `ContactRef`; never logged with names or numbers. */
private class LegacyContactsPort(private val service: MayaService) : ContactsPort {
    private val contacts: List<ContactRef> by lazy {
        service.loadContacts().mapIndexed { index, entry: ContactEntry ->
            ContactRef(
                contactId = index.toLong(),
                displayName = entry.name,
                number = PhoneNumbers.toE164(entry.number),
                hasWhatsApp = entry.onWhatsApp,
            )
        }
    }

    override fun all(): List<ContactRef> = contacts

    override fun byId(id: Long): ContactRef? = contacts.firstOrNull { it.contactId == id }
}

/** Legacy launchable apps and PackageManager lookups mapped to `AppRef`. */
private class LegacyPackagesPort(private val service: MayaService) : PackagesPort {
    override fun launchable(): List<AppRef> =
        service.executor?.listLaunchableApps()?.map { AppRef(it.packageName, it.label, null) } ?: emptyList()

    override fun isEnabled(pkg: String): Boolean = runCatching {
        service.packageManager.getApplicationInfo(pkg, 0).enabled
    }.getOrDefault(false)

    override fun resolves(i: IntentSpec): List<String> = runCatching {
        val intent = Intent(i.action).apply {
            i.dataUri?.let { data = Uri.parse(it) }
            i.pkg?.let { setPackage(it) }
            i.categories.forEach { addCategory(it) }
        }
        service.packageManager.queryIntentActivities(intent, 0).mapNotNull { it.activityInfo?.packageName }
    }.getOrDefault(emptyList())
}
