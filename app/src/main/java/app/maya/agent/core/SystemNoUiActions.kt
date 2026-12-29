package app.maya.agent.core

import android.os.Build

object SystemNoUiActions {
    const val GLOBAL_ACTION_MENU_COMPAT = 21
    const val GLOBAL_ACTION_MEDIA_PLAY_PAUSE_COMPAT = 22

    fun isGlobalMediaActionSupported(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= 35

    fun isAutomaticZenRuleRequired(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= 35

    fun isAppFunctionsSupported(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= 36
}
