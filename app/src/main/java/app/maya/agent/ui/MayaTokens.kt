package app.maya.agent.ui

import android.content.Context
import android.view.animation.PathInterpolator

object MayaTokens {
    const val SPACE_0 = 0
    const val SPACE_1 = 4
    const val SPACE_2 = 8
    const val SPACE_3 = 12
    const val SPACE_4 = 16
    const val SPACE_5 = 20
    const val SPACE_6 = 24
    const val SPACE_8 = 32
    const val SPACE_10 = 40
    const val SPACE_12 = 48

    const val MIN_TOUCH = SPACE_12
    const val MASCOT_SIZE = 56
    const val LOGO_BOX_SIZE = 72
    const val LOGO_IMG_SIZE = 56
    const val DOT_SIZE = SPACE_2

    const val RADIUS_SM = SPACE_3
    const val RADIUS_MD = SPACE_4
    const val RADIUS_LG = SPACE_6
    const val RADIUS_PILL = 999

    const val TEXT_DISPLAY = 36f
    const val TEXT_HEADLINE = 18f
    const val TEXT_TITLE = 16f
    const val TEXT_BODY = 14f
    const val TEXT_LABEL = 14f
    const val TEXT_CAPTION = 12f

    const val BREAKPOINT_MEDIUM_DP = 600
    const val BREAKPOINT_EXPANDED_DP = 840
    const val MAX_WIDTH_MEDIUM_DP = 600
    const val MAX_WIDTH_EXPANDED_DP = 960
    const val MAX_WIDTH_OVERLAY_DP = 560

    const val DURATION_PRESS_MS = 100L
    const val DURATION_RELEASE_MS = 200L
    val EASE_OUT = PathInterpolator(0.23f, 1f, 0.32f, 1f)

    fun dp(context: Context, value: Int): Int {
        return (value * context.resources.displayMetrics.density).toInt()
    }
}
