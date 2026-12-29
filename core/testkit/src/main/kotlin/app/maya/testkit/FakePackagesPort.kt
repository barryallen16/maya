package app.maya.testkit

import app.maya.contracts.AppRef
import app.maya.contracts.IntentSpec
import app.maya.contracts.PackagesPort

/** Scripted installed-package inventory and intent resolution; records every query. */
class FakePackagesPort(
    var launchableApps: List<AppRef> = emptyList(),
    var enabledPackages: Set<String> = emptySet(),
    var resolutions: Map<IntentSpec, List<String>> = emptyMap(),
) : PackagesPort {
    val enabledQueries = mutableListOf<String>()
    val resolutionQueries = mutableListOf<IntentSpec>()

    override fun launchable(): List<AppRef> = launchableApps

    override fun isEnabled(pkg: String): Boolean {
        enabledQueries += pkg
        return pkg in enabledPackages
    }

    override fun resolves(i: IntentSpec): List<String> {
        resolutionQueries += i
        return resolutions[i] ?: emptyList()
    }
}
