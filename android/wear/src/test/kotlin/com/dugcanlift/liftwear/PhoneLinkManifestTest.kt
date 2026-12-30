package com.dugcanlift.liftwear

import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The manifest, read as XML rather than through Robolectric, so the assertions are about the file
 * that ships.
 *
 * The permissions this pins are the reason the Wear app can talk to a phone at all — and the ones
 * it pins as *absent* are the reason it is allowed to. No internet and no Play Services is the
 * whole premise of this app; a link that quietly reintroduced either would have undone it.
 *
 * `wear/build.gradle.kts` declares the manifest as an input of the test task, so editing it alone
 * reruns this.
 */
class PhoneLinkManifestTest {
    private val manifest: Element by lazy {
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
            .documentElement
    }

    private fun named(tag: String, attribute: String = "name"): Map<String, Element> =
        manifest.getElementsByTagName(tag).let { nodes ->
            (0 until nodes.length).map { nodes.item(it) as Element }
                .associateBy { it.getAttributeNS(ANDROID, attribute) }
        }

    private val permissions get() = named("uses-permission")

    @Test fun `the watch may advertise and may connect`() {
        assertTrue(permissions.containsKey("android.permission.BLUETOOTH_ADVERTISE"))
        assertTrue(permissions.containsKey("android.permission.BLUETOOTH_CONNECT"))
    }

    @Test fun `the watch never scans, so it asks for no scan permission`() {
        // The peripheral is advertised *to*. A scan permission here would be a permission nothing
        // uses, and on this platform it drags a location question along with it.
        assertFalse(permissions.containsKey("android.permission.BLUETOOTH_SCAN"))
        assertFalse(permissions.containsKey("android.permission.ACCESS_FINE_LOCATION"))
        assertFalse(permissions.containsKey("android.permission.ACCESS_COARSE_LOCATION"))
    }

    @Test fun `the legacy pair is capped at the last API level that needs them`() {
        listOf("android.permission.BLUETOOTH", "android.permission.BLUETOOTH_ADMIN").forEach { name ->
            val element = requireNotNull(permissions[name]) { "$name is missing from the manifest" }
            assertEquals(name, "30", element.getAttributeNS(ANDROID, "maxSdkVersion"))
        }
    }

    @Test fun `there is still no internet permission`() {
        // The premise of this app. A phone link over Bluetooth is what lets that stay true.
        assertFalse(permissions.containsKey("android.permission.INTERNET"))
        assertFalse(permissions.containsKey("android.permission.ACCESS_NETWORK_STATE"))
    }

    @Test fun `there is still no Play Services`() {
        val text = File("src/main/AndroidManifest.xml").readText()
        assertFalse(text.contains("com.google.android.gms"))
        assertFalse(text.contains("com.google.android.wearable.datalayer"))
    }

    /**
     * Health Services arrived with the guided session, and it is the one dependency that could
     * plausibly have dragged Play Services in behind it. Its tree was read before it was added; this
     * is what keeps that true, in the file that decides what ships.
     */
    @Test fun `there is still no Play Services in the build file either`() {
        val build = File("build.gradle.kts").readText()
        listOf("play-services", "com.google.android.gms", "playServices").forEach { forbidden ->
            assertFalse("build.gradle.kts names $forbidden", build.contains(forbidden))
        }
        // And the heart rate really does come from AndroidX.
        assertTrue(build.contains("libs.androidx.health.services.client"))
    }

    @Test fun `the watch may read a heart rate, and works without one`() {
        // BODY_SENSORS up to Wear OS 5.1 (API 35); READ_HEART_RATE from Wear OS 6 (API 36), where it
        // replaced BODY_SENSORS for an app targeting 36 or higher.
        assertEquals("35", permissions.getValue("android.permission.BODY_SENSORS").getAttributeNS(ANDROID, "maxSdkVersion"))
        val heartRate = requireNotNull(permissions[HeartRateRecorder.READ_HEART_RATE]) { "READ_HEART_RATE is missing" }
        assertEquals("", heartRate.getAttributeNS(ANDROID, "maxSdkVersion"))
        // The buzz at the end of a rest interval. Install-time, so it asks nothing.
        assertTrue(permissions.containsKey("android.permission.VIBRATE"))
        val sensor = named("uses-feature")["android.hardware.sensor.heartrate"]
        assertNotNull(sensor)
        assertEquals("false", sensor!!.getAttributeNS(ANDROID, "required"))
    }

    @Test fun `the app is still declared standalone`() {
        val standalone = named("meta-data")["com.google.android.wearable.standalone"]
        assertNotNull(standalone)
        assertEquals("true", standalone!!.getAttributeNS(ANDROID, "value"))
    }

    @Test fun `Bluetooth LE is not required, because the watch works without it`() {
        val feature = named("uses-feature")["android.hardware.bluetooth_le"]
        assertNotNull(feature)
        assertEquals("false", feature!!.getAttributeNS(ANDROID, "required"))
    }

    @Test fun `nothing is backed up off the watch`() {
        val application = manifest.getElementsByTagName("application").item(0) as Element
        assertEquals("false", application.getAttributeNS(ANDROID, "allowBackup"))
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }

    // ---- the LIFT Today complication data source --------------------------------------------------

    private val service: Element by lazy {
        val nodes = manifest.getElementsByTagName("service")
        (0 until nodes.length).map { nodes.item(it) as Element }
            .single { it.getAttributeNS(ANDROID, "name") == ".LiftTodayComplicationService" }
    }

    private fun serviceMeta(name: String): String? {
        val nodes = service.getElementsByTagName("meta-data")
        return (0 until nodes.length).map { nodes.item(it) as Element }
            .firstOrNull { it.getAttributeNS(ANDROID, "name") == name }?.getAttributeNS(ANDROID, "value")
    }

    @Test fun `the data source is exported only behind the system's bind permission`() {
        assertEquals("true", service.getAttributeNS(ANDROID, "exported"))
        assertEquals("com.google.android.wearable.permission.BIND_COMPLICATION_PROVIDER", service.getAttributeNS(ANDROID, "permission"))
        val actions = service.getElementsByTagName("action")
        assertEquals(listOf("android.support.wearable.complications.ACTION_COMPLICATION_UPDATE_REQUEST"),
            (0 until actions.length).map { (actions.item(it) as Element).getAttributeNS(ANDROID, "name") })
    }

    @Test fun `it supports exactly long text, short text and ranged value`() {
        assertEquals("LONG_TEXT,SHORT_TEXT,RANGED_VALUE", serviceMeta("android.support.wearable.complications.SUPPORTED_TYPES"))
    }

    @Test fun `it is push-only, never polled`() {
        assertEquals("0", serviceMeta("android.support.wearable.complications.UPDATE_PERIOD_SECONDS"))
    }

    // ---- today's steps, for the face ---------------------------------------------------------------

    @Test fun `steps need only ACTIVITY_RECOGNITION, with still no location and no internet`() {
        assertTrue(permissions.containsKey("android.permission.ACTIVITY_RECOGNITION"))
        assertFalse(permissions.containsKey("android.permission.ACCESS_FINE_LOCATION"))
        assertFalse(permissions.containsKey("android.permission.ACCESS_COARSE_LOCATION"))
        assertFalse(permissions.containsKey("android.permission.INTERNET"))
        // Asked from the Goals screen with a button, never at install: no usesPermissionFlags, no sdk cap.
        assertEquals("", permissions.getValue("android.permission.ACTIVITY_RECOGNITION").getAttributeNS(ANDROID, "maxSdkVersion"))
    }

    @Test fun `the steps listener service is bound only by Health Services`() {
        val nodes = manifest.getElementsByTagName("service")
        val listener = (0 until nodes.length).map { nodes.item(it) as Element }
            .single { it.getAttributeNS(ANDROID, "name") == ".StepsListenerService" }
        assertEquals("true", listener.getAttributeNS(ANDROID, "exported"))
        assertEquals(
            "com.google.android.wearable.healthservices.permission.PASSIVE_DATA_BINDING",
            listener.getAttributeNS(ANDROID, "permission"),
        )
    }
}
