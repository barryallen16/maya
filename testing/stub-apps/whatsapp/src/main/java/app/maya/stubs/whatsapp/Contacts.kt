package app.maya.stubs.whatsapp

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import app.maya.stubs.core.WhatsAppLinks

data class Person(val name: String, val number: String)

object Contacts {
    fun all(context: Context): List<Person> {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val out = ArrayList<Person>()
        runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE",
            )?.use { c ->
                while (c.moveToNext() && out.size < 500) {
                    val name = c.getString(0)?.trim().orEmpty()
                    val number = c.getString(1)?.trim().orEmpty()
                    if (name.isNotEmpty() && number.any { it.isDigit() }) out.add(Person(name, number))
                }
            }
        }
        return out.distinctBy { it.name.lowercase() to it.number.filter(Char::isDigit).takeLast(10) }
    }

    fun nameFor(context: Context, phone: String): String? = all(context).firstOrNull { WhatsAppLinks.samePerson(it.number, phone) }?.name

    fun international(number: String): String {
        val plus = number.trim().startsWith("+")
        var d = number.filter { it.isDigit() }
        if (!plus) {
            d = d.trimStart('0')
            if (d.length == 10) d = "91$d"
        }
        return d
    }
}
