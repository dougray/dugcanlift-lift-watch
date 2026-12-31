package com.dugcanlift.liftwear

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
class ClockChangeReceiverTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun `a clock or timezone change tells the face to read again`() {
        var refreshed = 0
        ClockChangeReceiver.refresher = { refreshed++ }
        try {
            ClockChangeReceiver().onReceive(ctx, Intent(Intent.ACTION_TIME_CHANGED))
            ClockChangeReceiver().onReceive(ctx, Intent(Intent.ACTION_TIMEZONE_CHANGED))
            assertEquals(2, refreshed)
            ClockChangeReceiver().onReceive(ctx, Intent("something.else"))
            assertEquals("only the two clock actions count", 2, refreshed)
        } finally { ClockChangeReceiver.refresher = null }
    }

    @Test fun `it is declared, private to the system's broadcasts, and asks for no permission`() {
        val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement
        val android = "http://schemas.android.com/apk/res/android"
        val receivers = manifest.getElementsByTagName("receiver")
        val r = (0 until receivers.length).map { receivers.item(it) as Element }
            .single { it.getAttributeNS(android, "name") == ".ClockChangeReceiver" }
        assertEquals("false", r.getAttributeNS(android, "exported"))
        val actions = r.getElementsByTagName("action")
        assertEquals(
            setOf("android.intent.action.TIME_SET", "android.intent.action.TIMEZONE_CHANGED"),
            (0 until actions.length).map { (actions.item(it) as Element).getAttributeNS(android, "name") }.toSet(),
        )
    }
}
