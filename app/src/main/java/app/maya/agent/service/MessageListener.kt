package app.maya.agent.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Parcelable
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.maya.agent.core.CallCommand
import app.maya.agent.core.CallControl
import app.maya.agent.core.IncomingMessage
import app.maya.agent.core.MessageStore
import app.maya.agent.core.ReplyActionInfo
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps recent chat notifications in memory so the user can hear and answer them by voice, and
 * remembers the call notification's own buttons as a way to answer or end a call. Message text
 * never reaches the logs or the disk.
 */
class MessageListener : NotificationListenerService() {
    enum class ReplyResult { SENT, NO_ACCESS, NOT_FOUND, NO_REPLY_ACTION, EXPIRED }

    override fun onListenerConnected() {
        instance = this
        RawLog.log("notif", "connected")
        runCatching { activeNotifications }.getOrNull()?.forEach { capture(it) }
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        RawLog.log("notif", "disconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        runCatching { capture(sbn) }.onFailure { RawLog.log("notif", "error type=${it.javaClass.simpleName}") }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key == callKey) {
            callKey = null
            callActions = emptyList()
        }
        if (sbn.packageName in MessageStore.MESSAGE_APPS) {
            replyActions.remove(sbn.key)
            store.removeKey(sbn.key)
        }
    }

    private fun capture(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        if (n.category == Notification.CATEGORY_CALL) {
            callKey = sbn.key
            callActions = n.actions?.toList().orEmpty()
            RawLog.log("notif", "call pkg=${sbn.packageName} actions=${callActions.size}")
            return
        }
        if (sbn.packageName !in MessageStore.MESSAGE_APPS) return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0 || n.flags and Notification.FLAG_ONGOING_EVENT != 0) return
        val messages = extractMessages(sbn, n)
        val added = messages.count { store.add(it) }
        val actions = n.actions.orEmpty()
        val replyAt = MessageStore.pickReplyAction(
            actions.map { a ->
                ReplyActionInfo(
                    title = a.title?.toString().orEmpty(),
                    isReplySemantic = a.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY,
                    hasFreeFormInput = a.remoteInputs?.any { it.allowFreeFormInput } == true,
                )
            },
        )
        if (replyAt != null) replyActions[sbn.key] = actions[replyAt] else replyActions.remove(sbn.key)
        while (replyActions.size > MessageStore.DEFAULT_CAPACITY) replyActions.keys.firstOrNull()?.let { replyActions.remove(it) }
        RawLog.log("notif", "pkg=${sbn.packageName} messages=${messages.size} added=$added canReply=${replyAt != null} held=${store.size()}")
    }

    /** MessagingStyle notifications carry each message with its sender; others only a title and text. */
    @Suppress("DEPRECATION")
    private fun extractMessages(sbn: StatusBarNotification, n: Notification): List<IncomingMessage> {
        val extras = n.extras ?: return emptyList()
        val title = (extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: extras.getCharSequence(Notification.EXTRA_TITLE))
            ?.toString()?.trim().orEmpty()
        val isGroup = extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)
        val bundles: Array<Parcelable>? = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (!bundles.isNullOrEmpty()) {
            return bundles.mapNotNull { p ->
                val b = p as? Bundle ?: return@mapNotNull null
                val text = b.getCharSequence(KEY_TEXT)?.toString()?.trim().orEmpty()
                // A message without a sender is the user's own reply in the thread.
                val sender = (b.getCharSequence(KEY_SENDER) ?: b.getParcelable<Person>(KEY_SENDER_PERSON)?.name)
                    ?.toString()?.trim() ?: return@mapNotNull null
                IncomingMessage(
                    key = sbn.key,
                    app = sbn.packageName,
                    sender = sender,
                    text = text,
                    timeMs = b.getLong(KEY_TIME, sbn.postTime),
                    conversation = title.takeIf { isGroup && it.isNotEmpty() && it != sender },
                )
            }
        }
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.trim().orEmpty()
        if (title.isEmpty() || text.isEmpty()) return emptyList()
        return listOf(IncomingMessage(sbn.key, sbn.packageName, title, text, sbn.postTime))
    }

    companion object {
        private const val KEY_TEXT = "text"
        private const val KEY_TIME = "time"
        private const val KEY_SENDER = "sender"
        private const val KEY_SENDER_PERSON = "sender_person"

        val store = MessageStore()
        private val replyActions = ConcurrentHashMap<String, Notification.Action>()

        @Volatile
        private var callKey: String? = null

        @Volatile
        private var callActions: List<Notification.Action> = emptyList()

        @Volatile
        var instance: MessageListener? = null
            private set

        fun component(context: Context) = ComponentName(context, MessageListener::class.java)

        fun isGranted(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(component(context)) == true

        /** Opens Maya's own row in notification access, so a caregiver only has to flip one switch. */
        fun openAccessSettings(context: Context) {
            val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val ok = runCatching { context.startActivity(detail) }.isSuccess
            if (!ok) {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            RawLog.log("notif", "open_access detail=$ok")
        }

        /** Sends [text] through the newest reply action from [sender], without opening the app. */
        fun reply(context: Context, sender: String, text: String): ReplyResult {
            if (instance == null) return ReplyResult.NO_ACCESS
            val target = store.latestFrom(sender) { replyActions.containsKey(it) }
                ?: return if (store.recent(sender, 1).isEmpty()) ReplyResult.NOT_FOUND else ReplyResult.NO_REPLY_ACTION
            val action = replyActions[target.key] ?: return ReplyResult.NO_REPLY_ACTION
            val inputs = action.remoteInputs?.takeIf { it.isNotEmpty() } ?: return ReplyResult.NO_REPLY_ACTION
            val results = Bundle()
            inputs.filter { it.allowFreeFormInput }.forEach { results.putCharSequence(it.resultKey, text) }
            val intent = Intent()
            RemoteInput.addResultsToIntent(inputs, intent, results)
            RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            return try {
                action.actionIntent.send(context, 0, intent)
                RawLog.log("notif", "reply sent pkg=${target.app} chars=${text.length}")
                ReplyResult.SENT
            } catch (_: PendingIntent.CanceledException) {
                replyActions.remove(target.key)
                RawLog.log("notif", "reply expired pkg=${target.app}")
                ReplyResult.EXPIRED
            }
        }

        /** Presses the call notification's own Answer, Decline, Hang up or Speaker button. */
        fun pressCallAction(cmd: CallCommand): Boolean {
            val actions = callActions
            val at = CallControl.pickNotificationAction(cmd, actions.map { it.title?.toString().orEmpty() }) ?: return false
            return runCatching { actions[at].actionIntent.send() }.isSuccess
        }
    }
}
