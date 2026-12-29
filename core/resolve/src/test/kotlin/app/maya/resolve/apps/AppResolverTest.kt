package app.maya.resolve.apps

import app.maya.contracts.AppRef
import app.maya.contracts.TwinChoice
import app.maya.resolve.TestPackages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppResolverTest {
    private fun resolver(packages: TestPackages, twin: TwinChoice = TwinChoice.ASK) =
        AppResolver(packages) { twin }

    private fun app(pkg: String, label: String) = AppRef(pkg, label, null)

    @Test
    fun officialPackageWinsWhenEnabled() {
        val packages = TestPackages(
            launchableApps = listOf(
                app("com.google.android.youtube", "YouTube"),
                app("app.morphe.android.youtube", "YouTube"),
            ),
        )
        val m = resolver(packages).resolve("youtube")
        assertEquals("com.google.android.youtube", (m as AppMatch.Resolved).app.pkg)
    }

    @Test
    fun morpheEquivalentIsUsedWhenOfficialIsDisabled() {
        val packages = TestPackages(
            launchableApps = listOf(
                app("com.google.android.youtube", "YouTube"),
                app("app.morphe.android.youtube", "YouTube"),
            ),
            enabledPackages = setOf("app.morphe.android.youtube"),
        )
        val m = resolver(packages).resolve("youtube")
        assertEquals("app.morphe.android.youtube", (m as AppMatch.Resolved).app.pkg)
    }

    @Test
    fun disabledPackageIsSkipped() {
        val packages = TestPackages(
            launchableApps = listOf(
                app("com.google.android.apps.youtube.music", "YouTube Music"),
                app("app.morphe.android.apps.youtube.music", "YouTube Music"),
            ),
            enabledPackages = setOf("app.morphe.android.apps.youtube.music"),
        )
        val m = resolver(packages).resolve("yt music")
        assertEquals("app.morphe.android.apps.youtube.music", (m as AppMatch.Resolved).app.pkg)
    }

    @Test
    fun disabledOfficialFallsToMapsFork() {
        val packages = TestPackages(
            launchableApps = listOf(
                app("com.google.android.apps.maps", "Maps"),
                app("com.google.android.apps.mapslite", "Maps Go"),
            ),
            enabledPackages = setOf("com.google.android.apps.mapslite"),
        )
        val m = resolver(packages).resolve("google maps")
        assertEquals("com.google.android.apps.mapslite", (m as AppMatch.Resolved).app.pkg)
    }

    @Test
    fun zomatoStyleMissingAppIsNotInstalled() {
        val packages = TestPackages(
            launchableApps = listOf(app("com.google.android.youtube", "YouTube")),
            enabledPackages = setOf("com.google.android.youtube"),
        )
        val m = resolver(packages).resolve("zomato")
        assertEquals("zomato", (m as AppMatch.NotFound).appName)
    }

    @Test
    fun unknownAppIsNotInstalled() {
        val packages = TestPackages(launchableApps = listOf(app("com.google.android.youtube", "YouTube")))
        assertEquals("Synthetic App", (resolver(packages).resolve("Synthetic App") as AppMatch.NotFound).appName)
    }

    @Test
    fun webLinkFallbackResolvesWhenABrowserHandlerExists() {
        val packages = TestPackages(
            launchableApps = emptyList(),
            resolutions = listOf("com.android.chrome"),
        )
        val m = resolver(packages).resolve("youtube")
        assertTrue(m is AppMatch.WebLink)
        assertEquals("com.google.android.youtube", (m as AppMatch.WebLink).app.pkg)
    }

    @Test
    fun webLinkWithoutHandlerIsNotInstalled() {
        val packages = TestPackages(launchableApps = emptyList(), resolutions = emptyList())
        assertTrue(resolver(packages).resolve("youtube") is AppMatch.NotFound)
    }

    @Test
    fun twinChoicePicksTheWhatsAppCloneWhenChosen() {
        val packages = TestPackages(
            launchableApps = listOf(
                app("com.whatsapp", "WhatsApp"),
                app("com.whatsapp.twin", "WhatsApp (Clone)"),
            ),
            enabledPackages = setOf("com.whatsapp", "com.whatsapp.twin"),
        )
        assertEquals("com.whatsapp", (resolver(packages, TwinChoice.MAIN).resolve("whatsapp") as AppMatch.Resolved).app.pkg)
        assertEquals("com.whatsapp.twin", (resolver(packages, TwinChoice.CLONE).resolve("whatsapp") as AppMatch.Resolved).app.pkg)
    }

    @Test
    fun twoLaunchableAppsWithTheSameLabelAreAmbiguous() {
        val packages = TestPackages(
            launchableApps = listOf(
                app("com.example.a", "Synthetic Note"),
                app("com.example.b", "Synthetic Note"),
            ),
            enabledPackages = setOf("com.example.a", "com.example.b"),
        )
        val m = resolver(packages).resolve("Synthetic Note")
        assertTrue(m is AppMatch.Ambiguous)
        assertEquals(2, (m as AppMatch.Ambiguous).candidates.size)
    }
}
