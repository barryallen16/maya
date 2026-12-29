package app.maya.stubs.core

import android.app.Activity
import android.content.Intent
import android.os.Bundle

abstract class StubActivity : Activity() {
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

    protected open fun onNewLink(intent: Intent) {}

    fun record(type: String, vararg fields: Pair<String, Any?>): String =
        EventLog.record(this, type, linkedMapOf(*fields).apply { put("screen", screenName) })
}
