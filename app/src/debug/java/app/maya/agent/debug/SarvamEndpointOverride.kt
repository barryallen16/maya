package app.maya.agent.debug

import android.content.Context
import app.maya.agent.BuildConfig
import app.maya.agent.sarvam.SarvamEndpoint

internal object SarvamEndpointOverride {
    private const val PREFS = "maya_debug"
    private const val KEY_BASE_URL = "sarvam_base_url"

    fun saved(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return if (prefs.contains(KEY_BASE_URL)) prefs.getString(KEY_BASE_URL, null) else BuildConfig.DEBUG_SARVAM_BASE_URL
    }

    fun apply(context: Context): String = SarvamEndpoint.configure(saved(context))

    fun set(context: Context, url: String?): String {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (url == null) remove(KEY_BASE_URL) else putString(KEY_BASE_URL, url.trim())
        }.commit()
        return apply(context)
    }
}
