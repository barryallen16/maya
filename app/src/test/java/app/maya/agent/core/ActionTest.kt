package app.maya.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionTest {
    @Test
    fun parsesCoreActions() {
        assertEquals(Action.Tap(14), Action.parse("tap 14"))
        assertEquals(Action.Tap(4), Action.parse("tap [4]"))
        assertEquals(Action.Type(4, "DJ"), Action.parse("type [4] DJ"))
        assertNull(Action.parse("type #search_edit_text DJ"))
        assertNull(Action.parse("type [foo] DJ"))
        assertEquals(Action.Point(500, 820), Action.parse("point 500 820"))
        assertEquals(Action.Type(3, "hello amma"), Action.parse("type 3 hello amma"))
        assertEquals(Action.Type(null, "10 minutes"), Action.parse("type 10 minutes"))
        assertEquals(Action.Type(10, "minutes"), Action.parse("type [10] minutes"))
        assertEquals(Action.Type(null, "hi"), Action.parse("type hi"))
        assertEquals(Action.Scroll("down", null), Action.parse("scroll down"))
        assertEquals(Action.Scroll("up", 5), Action.parse("scroll 5 up"))
        assertNull(Action.parse("scroll sideways"))
        assertNull(Action.parse("scroll 5 sideways"))
        assertEquals(Action.Look, Action.parse("look"))
        assertEquals(Action.Ask("Which Vikram?"), Action.parse("ask Which Vikram?"))
        assertNull(Action.parse("ask   "))
        assertEquals(Action.Done("Timer set"), Action.parse("done Timer set"))
        assertNull(Action.parse("unknown action"))
    }

    @Test
    fun clampsPointCoordinates() {
        assertEquals(Action.Point(0, 1000), Action.parse("point -10 1500"))
    }

    @Test
    fun stripsPipeTailsAndXmlArtifactsFromActionLines() {
        assertEquals(Action.Tap(5), Action.parse("tap 5 | </invoke>"))
        assertEquals(Action.Tap(5), Action.parse("tap 5 | </arg_value> | </tool_call>"))
        assertEquals(Action.Tap(1), Action.parse("tap 1 vibe | scroll down | done"))
        assertEquals(Action.Tap(4), Action.parse("tap 4 | done Starred tasks shown"))
        assertEquals(Action.Look, Action.parse("look | done something"))
        assertEquals(Action.Type(1, "foo"), Action.parse("type 1 foo | tap 5 | done"))
        assertEquals(Action.Tap(5), Action.parse("tap 5 maya_e2e_dryrun_test"))
        assertEquals(Action.Done("49 active tasks"), Action.parse("done 49 active tasks </p>"))
    }

    @Test
    fun trimsInlineNextActionsFromTypeText() {
        assertEquals(
            Action.Type(6, "ellarum kilambittaangala?"),
            Action.parse("type 6 ellarum kilambittaangala? type 9 aama type 11 illa done ellarum"),
        )
        assertEquals(
            Action.Type(11, "illa"),
            Action.parse("type 11 illa done filled the poll"),
        )
        assertEquals(
            Action.Type(5, "I am done with work"),
            Action.parse("type 5 I am done with work"),
        )
    }

    @Test
    fun evaluatesPostTapRulesForCameraAndMusic() {
        assertTrue(PostTapRules.isCameraShutter("com.oneplus.camera", "com.oneplus.camera:id/primary_button_touch_receiver"))
        assertFalse(PostTapRules.isCameraShutter("com.oneplus.camera", "com.oneplus.camera:id/switch_camera_button"))

        assertTrue(
            PostTapRules.isBlockedMusicChromeTap(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = "app.morphe.android.apps.youtube.music:id/player_page",
                goal = "play the first matching result",
                playRequest = true,
            ),
        )
        assertTrue(
            PostTapRules.isBlockedMusicChromeTap(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = "app.morphe.android.apps.youtube.music:id/artist",
                goal = "play the first matching result",
                playRequest = true,
            ),
        )
        assertFalse(
            PostTapRules.isBlockedMusicChromeTap(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = null,
                goal = "play the first matching result",
                playRequest = true,
            ),
        )
        assertFalse(
            PostTapRules.isBlockedMusicChromeTap(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = "app.morphe.android.apps.youtube.music:id/player_page",
                goal = "pause the current song",
                playRequest = true,
            ),
        )

        assertEquals(
            "Playing Cinderella Gana",
            PostTapRules.musicAutoCompleteSummary(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = null,
                label = "Play Cinderella Gana",
                goal = "play Cinderella Gana",
                playRequest = true,
                musicActiveAfterTap = true,
                musicActiveBeforeTap = false,
            ),
        )
        assertNull(
            PostTapRules.musicAutoCompleteSummary(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = "app.morphe.android.apps.youtube.music:id/player_page",
                label = "0 minutes 10 seconds of 1 minute 59 seconds · Previous video · Play video",
                goal = "play Cinderella Gana",
                playRequest = true,
                musicActiveAfterTap = true,
                musicActiveBeforeTap = false,
            ),
        )
        assertNull(
            PostTapRules.musicAutoCompleteSummary(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = null,
                label = "Play Cinderella Gana",
                goal = "play Cinderella Gana",
                playRequest = true,
                musicActiveAfterTap = false,
                musicActiveBeforeTap = false,
            ),
        )
    }

    @Test
    fun musicAlreadyPlayingExitsOnMiniPlayerPauseOrMatchingTitle() {
        assertEquals(
            "Playing",
            PostTapRules.musicAlreadyPlayingSummary(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = "app.morphe.android.apps.youtube.music:id/mini_player_play_pause_replay_button",
                label = "Pause video",
                goal = "play something",
                playRequest = true,
            ),
        )
        assertEquals(
            "Playing Cinderella Gana",
            PostTapRules.musicAlreadyPlayingSummary(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = "app.morphe.android.apps.youtube.music:id/mini_player_metadata",
                label = "Cinderella Gana",
                goal = "play Cinderella Gana",
                playRequest = true,
            ),
        )
        assertEquals(
            "Playing Cinderella Gana",
            PostTapRules.musicAlreadyPlayingSummary(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = "app.morphe.android.apps.youtube.music:id/mini_player_metadata",
                label = "Cinderella Gana",
                goal = "play some track",
                playRequest = true,
                miniPlayerLabels = listOf("Pause video"),
            ),
        )
        assertNull(
            PostTapRules.musicAlreadyPlayingSummary(
                pkg = DeepLinks.YOUTUBE_MUSIC_MORPHE,
                viewId = "app.morphe.android.apps.youtube.music:id/mini_player_metadata",
                label = "Other Song",
                goal = "play Cinderella Gana",
                playRequest = true,
                miniPlayerLabels = listOf("Play video"),
            ),
        )
    }

    @Test
    fun parsesProseFollowedByDoneAndUnwrapsAngleBrackets() {
        val raw = "Towel, Charger, 2 sets of night dress, 3 sets of dress-னு 4 tasks visible-ஆ இருக்கு. done <4 tasks read: Towel, Charger>"
        assertEquals(Action.Done("4 tasks read: Towel, Charger"), Action.parse(raw))
        assertEquals(Action.Done("Finished"), Action.parse("done <Finished>"))
    }
}
