package app.maya.agent.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.LauncherApps
import android.content.res.XmlResourceParser
import android.os.Process
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

data class ShortcutBinding(
    val packageName: String,
    val shortcutId: String,
    val label: String,
    val capabilityKey: String? = null,
)

object ShortcutHelper {
    private const val SHORTCUTS_META_DATA = "android.app.shortcuts"

    fun parseShortcutsXml(pkg: String, xmlText: String): List<ShortcutBinding> {
        if (xmlText.isBlank()) return emptyList()
        val doc = try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            }
            factory.newDocumentBuilder().parse(InputSource(StringReader(xmlText)))
        } catch (_: Exception) {
            return emptyList()
        }
        val nodes = doc.getElementsByTagName("shortcut")
        val results = mutableListOf<ShortcutBinding>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val enabled = el.attr("enabled")
            if (enabled.equals("false", ignoreCase = true)) continue
            val id = el.attr("shortcutId").orEmpty().trim()
            if (id.isEmpty()) continue
            val label = el.attr("shortcutShortLabel")?.trim()?.takeIf { it.isNotEmpty() }
                ?: el.attr("shortcutLongLabel")?.trim()?.takeIf { it.isNotEmpty() }
                ?: ""
            val capNodes = el.getElementsByTagName("capability-binding")
            var capabilityKey: String? = null
            for (j in 0 until capNodes.length) {
                val cap = capNodes.item(j) as? Element ?: continue
                val key = cap.attr("key")?.trim()?.takeIf { it.isNotEmpty() }
                if (key != null) {
                    capabilityKey = key
                    break
                }
            }
            results.add(
                ShortcutBinding(
                    packageName = pkg,
                    shortcutId = id,
                    label = label,
                    capabilityKey = capabilityKey,
                ),
            )
        }
        return results
    }

    fun discoverStaticShortcuts(context: Context): List<ShortcutBinding> {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = try {
            pm.queryIntentActivities(launcher, PackageManager.GET_META_DATA)
        } catch (_: Exception) {
            return emptyList()
        }
        val seen = mutableSetOf<String>()
        val results = mutableListOf<ShortcutBinding>()
        for (info in activities) {
            val activityInfo = info.activityInfo ?: continue
            val pkg = activityInfo.packageName ?: continue
            val parser = try {
                activityInfo.loadXmlMetaData(pm, SHORTCUTS_META_DATA)
            } catch (_: Exception) {
                null
            } ?: continue
            val xml = parser.use { readXmlToText(it, pm, pkg) }
            for (binding in parseShortcutsXml(pkg, xml)) {
                val dedupeKey = "${binding.packageName}:${binding.shortcutId}"
                if (seen.add(dedupeKey)) results.add(binding)
            }
        }
        return results
    }

    fun canHostShortcuts(context: Context): Boolean {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return false
        return try {
            launcherApps.hasShortcutHostPermission()
        } catch (_: Exception) {
            false
        }
    }

    fun launchDynamicShortcut(context: Context, pkg: String, shortcutId: String): Boolean {
        val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return false
        return try {
            if (!launcherApps.hasShortcutHostPermission()) return false
            launcherApps.startShortcut(pkg, shortcutId, null, null, Process.myUserHandle())
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun Element.attr(localName: String): String? {
        if (hasAttribute("android:$localName")) return getAttribute("android:$localName")
        if (hasAttribute(localName)) return getAttribute(localName)
        return null
    }

    private fun readXmlToText(parser: XmlResourceParser, pm: PackageManager, pkg: String): String {
        val sb = StringBuilder()
        var event = try {
            parser.eventType
        } catch (_: Exception) {
            return ""
        }
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name ?: break
                    sb.append('<').append(tag)
                    for (i in 0 until parser.attributeCount) {
                        val name = parser.getAttributeName(i) ?: continue
                        val raw = parser.getAttributeValue(i) ?: ""
                        val value = resolveLabelIfRef(name, raw, parser, i, pm, pkg)
                        sb.append(' ').append(name).append("=\"").append(escapeXml(value)).append('"')
                    }
                    sb.append('>')
                }
                XmlPullParser.END_TAG -> {
                    val tag = parser.name ?: break
                    sb.append("</").append(tag).append('>')
                }
            }
            event = try {
                parser.next()
            } catch (_: Exception) {
                break
            }
        }
        return sb.toString()
    }

    private fun resolveLabelIfRef(
        name: String,
        raw: String,
        parser: XmlResourceParser,
        index: Int,
        pm: PackageManager,
        pkg: String,
    ): String {
        if (name != "shortcutShortLabel" && name != "shortcutLongLabel") return raw
        if (!raw.startsWith("@")) return raw
        val resId = parser.getAttributeResourceValue(index, 0)
        if (resId == 0) return raw
        return try {
            pm.getResourcesForApplication(pkg).getString(resId)
        } catch (_: Exception) {
            raw
        }
    }

    private fun escapeXml(value: String): String =
        value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
