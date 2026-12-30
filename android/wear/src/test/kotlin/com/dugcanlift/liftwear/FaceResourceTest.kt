package com.dugcanlift.liftwear

import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The watch face module, read as files. `:face` is code-free (Watch Face Format, version 1), so the
 * only things that can go wrong are in its XML and its build file, and this reads both.
 *
 * It also pins a product decision: the face is built in `ci.yml` only. `release.yml` never names it,
 * so no release can carry it, sign it or list it.
 */
class FaceResourceTest {
    private val faceDir = File(System.getProperty("faceDir") ?: error("faceDir is not set"))
    private val androidDir = faceDir.canonicalFile.parentFile!!
    private val repoRoot = androidDir.parentFile!!
    private val ANDROID = "http://schemas.android.com/apk/res/android"
    private val source = "com.dugcanlift.liftwear/com.dugcanlift.liftwear.LiftTodayComplicationService"

    private fun parse(file: File): Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

    private val manifest: Element get() = parse(faceDir.resolve("src/main/AndroidManifest.xml")).documentElement
    private val watchface: Document get() = parse(faceDir.resolve("src/main/res/raw/watchface.xml"))
    private val buildFile: String get() = faceDir.resolve("build.gradle.kts").readText()

    private fun count(tag: String) = manifest.getElementsByTagName(tag).length

    @Test fun `the face is resource-only`() {
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("false", application.getAttributeNS(ANDROID, "hasCode"))
        listOf("activity", "service", "receiver", "provider", "uses-permission").forEach { assertEquals(it, 0, count(it)) }
    }

    @Test fun `it declares WFF version 1 and minSdk 33`() {
        val properties = manifest.getElementsByTagName("property")
        val version = (0 until properties.length).map { properties.item(it) as Element }
            .single { it.getAttributeNS(ANDROID, "name") == "com.google.wear.watchface.format.version" }
        assertEquals("1", version.getAttributeNS(ANDROID, "value"))
        assertTrue(buildFile.contains("minSdk = 33"))
        assertTrue(buildFile.contains("applicationId = \"com.dugcanlift.liftwear.face\""))
    }

    @Test fun `it has no dependencies and no Kotlin plugin`() {
        assertFalse(buildFile.contains("implementation("))
        assertFalse(buildFile.contains("api("))
        assertFalse(buildFile.lowercase().contains("kotlin"))
        assertFalse("never signed", buildFile.contains("signingConfig"))
    }

    @Test fun `watchface xml is well-formed WFF`() {
        val root = watchface.documentElement
        assertEquals("WatchFace", root.tagName)
        assertEquals("450", root.getAttribute("width"))
        assertEquals("450", root.getAttribute("height"))
        assertEquals(1, root.getElementsByTagName("Scene").length)
    }

    @Test fun `three slots, all defaulting to the LIFT data source`() {
        val slots = watchface.getElementsByTagName("ComplicationSlot")
        val bySlot = (0 until slots.length).map { slots.item(it) as Element }.associateBy { it.getAttribute("slotId") }
        assertEquals(setOf("1", "2", "3"), bySlot.keys)
        val want = mapOf("1" to "LONG_TEXT", "2" to "SHORT_TEXT", "3" to "RANGED_VALUE")
        want.forEach { (id, type) ->
            val slot = bySlot.getValue(id)
            assertEquals("$type EMPTY", slot.getAttribute("supportedTypes"))
            val policy = slot.getElementsByTagName("DefaultProviderPolicy").item(0) as Element
            assertEquals(source, policy.getAttribute("primaryProvider"))
            assertEquals(type, policy.getAttribute("primaryProviderType"))
            assertEquals("EMPTY", policy.getAttribute("defaultSystemProvider"))
            assertEquals("EMPTY", policy.getAttribute("defaultSystemProviderType"))
        }
    }

    @Test fun `the face names a data source that exists`() {
        val wear = parse(androidDir.resolve("wear/src/main/AndroidManifest.xml")).documentElement
        val services = wear.getElementsByTagName("service")
        val names = (0 until services.length).map { (services.item(it) as Element).getAttributeNS(ANDROID, "name") }
        assertTrue(names.contains(".${source.substringAfterLast('.')}"))
        assertEquals("com.dugcanlift.liftwear", source.substringBefore('/'))
    }

    @Test fun `release workflow never mentions the face, and ci does`() {
        val workflows = repoRoot.resolve(".github/workflows")
        val release = workflows.resolve("release.yml").readText()
        assertFalse(release.contains(":face"))
        assertFalse(release.contains("face/"))
        val ci = workflows.resolve("ci.yml").readText()
        assertTrue(ci.contains(":face:lintDebug"))
        assertTrue(ci.contains("face/build/outputs/apk/debug/face-debug.apk"))
    }
}
