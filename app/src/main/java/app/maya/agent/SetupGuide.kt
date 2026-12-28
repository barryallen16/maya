package app.maya.agent

/**
 * Screenshot walkthrough for the two blocks people hit when sideloading Maya: Play Protect
 * stopping the install, and Android 13+ graying out the Accessibility toggle. The images and
 * captions are the ones from the GitHub Pages guide, bundled here so the fix is visible inside
 * the app at the moment the toggle is stuck.
 */
object SetupGuide {
    const val SARVAM_KEY_URL = "https://indus.sarvam.ai"

    data class GuideStep(val imageRes: Int, val imageFile: String, val title: String, val caption: String)

    val STEPS = listOf(
        GuideStep(
            R.drawable.setup_play_store_home,
            "setup_play_store_home.jpg",
            "Pause Play Protect: step 1 of 5",
            "Open the Play Store and tap your profile icon in the top right.",
        ),
        GuideStep(
            R.drawable.setup_play_protect_menu,
            "setup_play_protect_menu.jpg",
            "Pause Play Protect: step 2 of 5",
            "Tap Play Protect in the menu.",
        ),
        GuideStep(
            R.drawable.setup_play_protect_gear,
            "setup_play_protect_gear.jpg",
            "Pause Play Protect: step 3 of 5",
            "Tap the gear icon in the top right.",
        ),
        GuideStep(
            R.drawable.setup_play_protect_toggle,
            "setup_play_protect_toggle.jpg",
            "Pause Play Protect: step 4 of 5",
            "Turn off Scan apps with Play Protect.",
        ),
        GuideStep(
            R.drawable.setup_play_protect_pause,
            "setup_play_protect_pause.jpg",
            "Pause Play Protect: step 5 of 5",
            "Tap Pause, then install the Maya APK. Play Protect turns itself back on the next day.",
        ),
        GuideStep(
            R.drawable.setup_restricted_blocked,
            "setup_restricted_blocked.jpg",
            "Unlock Accessibility: step 1 of 3",
            "Android keeps the toggle grayed out until restricted settings are allowed for Maya.",
        ),
        GuideStep(
            R.drawable.setup_restricted_app_info,
            "setup_restricted_app_info.jpg",
            "Unlock Accessibility: step 2 of 3",
            "Open Settings, then Apps, then Maya. Tap the three dots at the top right, tap Allow restricted settings, and confirm.",
        ),
        GuideStep(
            R.drawable.setup_restricted_unlocked,
            "setup_restricted_unlocked.jpg",
            "Unlock Accessibility: step 3 of 3",
            "Go back to Maya's Accessibility setting and switch it on.",
        ),
        GuideStep(
            R.drawable.setup_assistant_settings,
            "setup_assistant_settings.jpg",
            "Default assistant: step 1 of 4",
            "Tap Default digital assistant app.",
        ),
        GuideStep(
            R.drawable.setup_assistant_picker,
            "setup_assistant_picker.jpg",
            "Default assistant: step 2 of 4",
            "Choose Maya from the list.",
        ),
        GuideStep(
            R.drawable.setup_assistant_confirm,
            "setup_assistant_confirm.jpg",
            "Default assistant: step 3 of 4",
            "Tap OK to confirm.",
        ),
        GuideStep(
            R.drawable.setup_assistant_done,
            "setup_assistant_done.jpg",
            "Default assistant: step 4 of 4",
            "Maya is selected. Go back to the app.",
        ),
    )

    /** First screenshot of the restricted-settings fix, shown from the Accessibility step. */
    const val RESTRICTED_START = 5
    const val ASSISTANT_START = 8
}
