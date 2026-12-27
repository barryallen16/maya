# Hands-free calls and messages

## Can Maya hear "Hey Maya, end call" during a call?

Yes, but only under two conditions. From Android's
[Sharing audio input](https://developer.android.com/media/platform/sharing-audio-input) guide: a
voice call is active when the audio mode is `MODE_IN_CALL` or `MODE_IN_COMMUNICATION`, and an
accessibility service is one of the apps allowed to capture audio then. AOSP's
`AudioPolicyService::updateUidStates_l` narrows this. It allows capture only if the service is on
top and records from `VOICE_RECOGNITION` or `HOTWORD`; every other app gets silence.

What this means for Maya:
- Maya's overlay mascot must be visible.
- Recording must use `VOICE_RECOGNITION`, which `AudioIO.recordWav` already does.
- The wake-word detector uses `MIC`, so during a call it receives silence. That is acceptable: the
  mascot tap still works.
- Ringing (`MODE_RINGTONE`) is not a voice call, so capture works normally then.

## Policy implemented

- **Ringing:** the wake word works, and only "answer" or "decline" runs.
- **In a call:** only "end" or "speaker" runs. Anything else gets a short spoken hint and never
  reaches the planner or the screen agent.
- **Routing:** Maya never changes audio routing during a call. Speakerphone is pressed through the
  dialer's own notification action or on-screen button.

**Ways to act**, tried in order (`service/CallActions.kt`):
1. `TelecomManager.acceptRingingCall()` / `endCall()`. These need `ANSWER_PHONE_CALLS`; they are
   deprecated since API 29 but still present.
2. The call notification's buttons.
3. The on-screen buttons, by view id, label or custom accessibility action. Ids were read from the
   phone's own `com.android.incallui` (HyperOS):
   - view ids: `answer`, `answer_call`, `incoming_answer`, `incoming_reject`, `reject_call`,
     `endCall`, `hangup`, `hangup_call`, `primary_hang_up`;
   - labels: "Answer", "Decline", "End".

## Reading and replying to messages

- `service/MessageListener.kt` is a NotificationListenerService. It keeps the latest chat
  notifications (WhatsApp, SMS, Telegram, Instagram, Gmail) in `core/MessageStore.kt`. The store is
  in memory only, holds up to 50 messages, expires them after 6 hours, and drops re-posts.
- "Read my messages" and "Vikram enna sonnaan" read them aloud.
- Replies go through the notification's RemoteInput (direct reply without opening the app), only
  after a spoken yes.
- Notification access is granted once. Maya opens its own settings entry; for testing:
  `adb shell cmd notification allow_listener app.maya.agent/app.maya.agent.service.MessageListener`.

## Open questions

- Not yet tested live:
  - capture during a call on HyperOS;
  - whether the overlay counts as "on top";
  - real notification shapes.
- Answer, decline and end run without a yes/no, to save ringing time. A caller on speakerphone
  saying "Hey Maya, end call" could therefore hang up.
- WhatsApp calls show as in-call, but `endCall()` cannot end them.
