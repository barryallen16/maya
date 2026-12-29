package app.maya.agent.core

import android.Manifest
import android.app.Notification
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import android.provider.ContactsContract
import java.util.TimeZone

data class CalendarEventSpec(
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val description: String = "",
    val location: String = "",
)

data class ContactInsertSpec(
    val displayName: String,
    val phoneNumber: String,
)

object HeadlessProviders {
    fun validateCalendarEvent(spec: CalendarEventSpec): String? {
        if (spec.title.isBlank()) return "Event title is required"
        if (spec.startMs <= 0L) return "Event start time must be positive"
        if (spec.endMs <= spec.startMs) return "Event end time must be after start time"
        return null
    }

    fun validateContactInsert(spec: ContactInsertSpec): String? {
        if (spec.displayName.isBlank()) return "Contact name is required"
        if (spec.phoneNumber.count { it.isDigit() } < 7) return "Phone number must have at least 7 digits"
        return null
    }

    fun insertCalendarEvent(context: Context, spec: CalendarEventSpec, calendarId: Long = 1L): Long? {
        if (validateCalendarEvent(spec) != null) return null
        if (context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED) return null
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, calendarId)
            put(CalendarContract.Events.TITLE, spec.title.trim())
            put(CalendarContract.Events.DESCRIPTION, spec.description.trim())
            put(CalendarContract.Events.EVENT_LOCATION, spec.location.trim())
            put(CalendarContract.Events.DTSTART, spec.startMs)
            put(CalendarContract.Events.DTEND, spec.endMs)
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        }
        return runCatching {
            context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                ?.lastPathSegment
                ?.toLongOrNull()
        }.getOrNull()
    }

    fun insertContact(context: Context, spec: ContactInsertSpec): Boolean {
        if (validateContactInsert(spec) != null) return false
        if (context.checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED) return false
        val ops = ArrayList<ContentProviderOperation>().apply {
            add(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                    .build(),
            )
            add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                    )
                    .withValue(
                        ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME,
                        spec.displayName.trim(),
                    )
                    .build(),
            )
            add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                    )
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, spec.phoneNumber.trim())
                    .withValue(
                        ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE,
                    )
                    .build(),
            )
        }
        return runCatching {
            context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops).isNotEmpty()
        }.getOrDefault(false)
    }

    fun canSendRemoteInput(notificationActions: List<Notification.Action>?): Boolean =
        notificationActions?.any { action ->
            action.remoteInputs?.any { it.allowFreeFormInput } == true
        } == true
}
