package app.maya.stubs.core

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Base for every stub screen: records each intent it receives before any UI work, so a record
 * exists even if the screen later fails. A recreated activity (rotation) is not recorded twice.
 */
abstract class StubActivity : Activity() {
    /** The name written to `activity` in intent records. */
    open val screenName: String get() = javaClass.simpleName

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            EventLog.recordIntent(this, screenName, intent, "create", referrer?.toString())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        EventLog.recordIntent(this, screenName, intent, "new_intent", referrer?.toString())
        onNewLink(intent)
    }

    /** Called when a running screen gets a new intent (singleTask/singleTop); rebind the UI here. */
    protected open fun onNewLink(intent: Intent) {}

    fun record(type: String, vararg fields: Pair<String, Any?>): String =
        EventLog.record(this, type, linkedMapOf(*fields).apply { put("screen", screenName) })
}
