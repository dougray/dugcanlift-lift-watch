package com.dugcanlift.liftkit.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SHARED SOURCE — identical in `dugcanlift-lift-watch` and `dugcanlift-lift`. See [LinkProtocol]'s
 * file comment.
 *
 * Version 6's whole content: the shopping list on the watch. The phone pushes the list it shows, by
 * aisle (`SHOPPING_LIST_PUSHED`, 0x14); the watch sends a tick back (`SHOPPING_TICK`, 0x24). What this
 * pins: the bytes; the caps (200 lines, 80 bytes a string, one message); strict decoding; and that a
 * link that settled below 6 carries neither message in either direction.
 */
class LinkShoppingTest {
    private val phoneNonce = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
    private val watchNonce = byteArrayOf(9, 10, 11, 12, 13, 14, 15, 16)

    private fun linked(): Pair<LinkSession, LinkSession> {
        val phone = LinkSession(LinkRole.CENTRAL, "Pixel 8", phoneNonce, alreadyPaired = true)
        val watch = LinkSession(LinkRole.PERIPHERAL, "Galaxy Watch6", watchNonce, alreadyPaired = true)
        watch.start()
        phone.receive(watch.receive(phone.start().send.single()).send.single())
        assertEquals(LinkState.READY, phone.state)
        return phone to watch
    }

    private fun watchBelow(peerMax: Int): LinkSession {
        val watch = LinkSession(LinkRole.PERIPHERAL, "Galaxy Watch6", watchNonce, alreadyPaired = true)
        watch.start()
        watch.receive(
            LinkMessage(MessageType.HELLO, LinkPayloads.encodeHello(Hello(1, peerMax, null, "Old phone", phoneNonce)))
        )
        assertEquals(peerMax, watch.negotiatedVersion)
        return watch
    }

    private fun phoneBelow(watchMax: Int): LinkSession {
        val phone = LinkSession(LinkRole.CENTRAL, "Pixel 8", phoneNonce, alreadyPaired = true)
        phone.start()
        phone.receive(
            LinkMessage(MessageType.HELLO_ACK, LinkPayloads.encodeHello(Hello(1, watchMax, watchMax, "Old watch", watchNonce)))
        )
        assertEquals(watchMax, phone.negotiatedVersion)
        return phone
    }

    private fun line(i: Int, name: String = "item $i") =
        ShoppingSnapshot.Line("key $i", name, "$i g", ticked = i % 2 == 0)

    private fun utf8(s: String) = s.toByteArray(Charsets.UTF_8).size

    // ---- the bytes ------------------------------------------------------------------------------

    @Test fun `the opcodes and version are the ones the protocol document states`() {
        assertEquals(0x14, MessageType.SHOPPING_LIST_PUSHED.code)
        assertEquals(0x24, MessageType.SHOPPING_TICK.code)
        assertEquals(6, LinkProtocol.VERSION)
        assertEquals(6, LinkProtocol.VERSION_WITH_SHOPPING_LIST)
    }

    @Test fun `shoppingListRoundTrips`() {
        listOf(LinkFixtures.shoppingList, LinkFixtures.shoppingListWithNote).forEach {
            assertEquals(it, LinkPayloads.decodeShoppingList(LinkPayloads.encodeShoppingList(it)))
        }
    }

    @Test fun `aTickRoundTrips`() {
        listOf(
            LinkFixtures.shoppingTick,
            ShoppingTick(LinkFixtures.ADDED_LEMONS, ticked = false, atEpochSec = 0),
            ShoppingTick("x", ticked = true, atEpochSec = 0xFFFFFFFFL),
        ).forEach { assertEquals(it, LinkPayloads.decodeShoppingTick(LinkPayloads.encodeShoppingTick(it))) }
    }

    @Test fun `a tick is its key, one byte of ticked and a big-endian u32`() {
        // Written by hand from the document: "garlic" is 0006 + six bytes, ticked 01, and
        // 1_796_040_125 is 0x6b0d65bd.
        assertEquals("00066761726c6963016b0d65bd", LinkFixtures.hex(LinkPayloads.encodeShoppingTick(LinkFixtures.shoppingTick)))
    }

    @Test fun `an empty list is a time and a zero`() {
        val empty = ShoppingSnapshot(1_796_040_000L, emptyList())
        assertTrue(empty.isEmpty)
        assertEquals("6b0d654000", LinkFixtures.hex(LinkPayloads.encodeShoppingList(empty)))
        assertEquals(empty, LinkPayloads.decodeShoppingList(LinkFixtures.unhex("6b0d654000")))
    }

    // ---- the caps -------------------------------------------------------------------------------

    @Test fun `aHugeListIsCapped`() {
        // 250 lines over three aisles: the first 200 go, in order, and the aisle the cut falls in
        // keeps what it had.
        val huge = ShoppingSnapshot(
            1L,
            listOf(
                ShoppingSnapshot.Section("produce", "Produce", (0 until 120).map { line(it) }),
                ShoppingSnapshot.Section("pantry", "Pantry", (120 until 220).map { line(it) }),
                ShoppingSnapshot.Section("other", "Other", (220 until 250).map { line(it) }),
            ),
        )
        val sent = LinkPayloads.decodeShoppingList(LinkPayloads.encodeShoppingList(huge))
        assertEquals(200, sent.lineCount)
        assertEquals(listOf("produce", "pantry"), sent.sections.map { it.aisle })
        assertEquals("key 199", sent.sections.last().lines.last().key)

        // A 300-byte name arrives as at most 80 bytes, cut on a character boundary: 'é' is two bytes,
        // so 80 bytes of them is 40 of them, and an odd budget never leaves half of one.
        val long = ShoppingSnapshot(1L, listOf(ShoppingSnapshot.Section("other", "Other", listOf(line(1, "é".repeat(150))))))
        val cut = LinkPayloads.decodeShoppingList(LinkPayloads.encodeShoppingList(long)).sections.single().lines.single()
        assertEquals("é".repeat(40), cut.name)
        assertEquals("x".repeat(79), ShoppingSnapshot.cap("x".repeat(79) + "é"))
        // A four-byte emoji at the edge is left off whole, never split into a lone surrogate.
        val emoji = ShoppingSnapshot.cap("x".repeat(78) + "🥕")
        assertEquals("x".repeat(78), emoji)
    }

    @Test fun `the worst list there could be still fits one message`() {
        // 200 aisles of one line, every string at its full 80 bytes and every line with a note: about
        // 98 KB uncapped. What goes out must fit the 64 KiB reassembly bound and arrive whole.
        val full = "y".repeat(200)
        val worst = ShoppingSnapshot(
            1L,
            (0 until 200).map { i ->
                ShoppingSnapshot.Section(
                    "$i$full", "$i$full",
                    listOf(ShoppingSnapshot.Line("$i$full", full, full, ticked = true, note = full)),
                )
            },
        )
        val payload = LinkPayloads.encodeShoppingList(worst)
        assertTrue("${payload.size} bytes", payload.size <= LinkCodec.MAX_MESSAGE_BYTES)
        val sent = LinkPayloads.decodeShoppingList(payload)
        assertTrue(sent.lineCount in 100 until 200)
        sent.sections.flatMap { it.lines }.forEach { assertTrue(utf8(it.note!!) <= 80) }

        // And through a codec at the BLE floor, to the other side's codec, whole.
        val out = LinkCodec()
        val inbound = LinkCodec()
        val frames = out.frames(LinkMessage(MessageType.SHOPPING_LIST_PUSHED, payload))
        val complete = frames.map { inbound.accept(it) }.last() as CodecEvent.Complete
        assertEquals(sent, LinkPayloads.decodeShoppingList(complete.message.payload))
    }

    @Test fun `a blank note travels as none and a line with no key is not sent`() {
        val s = ShoppingSnapshot(
            1L,
            listOf(
                ShoppingSnapshot.Section(
                    "other", "Other",
                    listOf(
                        ShoppingSnapshot.Line("a", "a", "", ticked = false, note = "  "),
                        ShoppingSnapshot.Line("", "no key", "", ticked = false),
                    ),
                ),
                ShoppingSnapshot.Section("spices", "Spices", listOf(ShoppingSnapshot.Line("", "no key", "", ticked = false))),
            ),
        )
        val sent = LinkPayloads.decodeShoppingList(LinkPayloads.encodeShoppingList(s))
        assertEquals(listOf(ShoppingSnapshot.Line("a", "a", "", ticked = false)), sent.sections.single().lines)
    }

    @Test fun `a tick for a cut key is the key the watch was sent`() {
        val longKey = "k".repeat(120)
        val s = ShoppingSnapshot(1L, listOf(ShoppingSnapshot.Section("other", "Other", listOf(ShoppingSnapshot.Line(longKey, "n", "", false)))))
        val seen = LinkPayloads.decodeShoppingList(LinkPayloads.encodeShoppingList(s)).sections.single().lines.single().key
        assertEquals(ShoppingSnapshot.cap(longKey), seen)
        assertThrows(IllegalArgumentException::class.java) { ShoppingTick(longKey, true, 1L) }
        assertEquals(seen, ShoppingTick(seen, true, 1L).key)
    }

    // ---- strict decoding --------------------------------------------------------------------------

    @Test fun `aTickedByteOtherThanZeroOrOneIsRefused`() {
        assertThrows(LinkDecodeException::class.java) { LinkPayloads.decodeShoppingTick(LinkFixtures.unhex("00066761726c6963026b0d65bd")) }
        assertThrows(LinkDecodeException::class.java) { LinkPayloads.decodeShoppingTick(LinkFixtures.unhex("00066761726c6963ff6b0d65bd")) }
    }

    @Test fun `trailingBytesAreRefused`() {
        assertThrows(LinkDecodeException::class.java) { LinkPayloads.decodeShoppingTick(LinkFixtures.unhex("00066761726c6963016b0d65bd00")) }
        assertThrows(LinkDecodeException::class.java) { LinkPayloads.decodeShoppingList(LinkFixtures.unhex("6b0d65400000")) }
        assertThrows(LinkDecodeException::class.java) { LinkPayloads.decodeShoppingTick(LinkFixtures.unhex("00066761726c6963016b0d65")) }
    }

    @Test fun `a reserved line flag, an empty aisle, an empty key or an empty note is refused`() {
        // One aisle "o"/"O", one line key "k", name "n", amounts "", then flags.
        val head = "00000001" + "01" + "00016f" + "00014f" + "01" + "00016b" + "00016e" + "0000"
        assertEquals("k", LinkPayloads.decodeShoppingList(LinkFixtures.unhex(head + "01")).sections.single().lines.single().key)
        assertThrows(LinkDecodeException::class.java) { LinkPayloads.decodeShoppingList(LinkFixtures.unhex(head + "04")) }
        assertThrows(LinkDecodeException::class.java) { LinkPayloads.decodeShoppingList(LinkFixtures.unhex(head + "02" + "0000")) }
        assertThrows(LinkDecodeException::class.java) {
            LinkPayloads.decodeShoppingList(LinkFixtures.unhex("00000001" + "01" + "00016f" + "00014f" + "00"))
        }
        assertThrows(LinkDecodeException::class.java) {
            LinkPayloads.decodeShoppingList(LinkFixtures.unhex("00000001" + "01" + "00016f" + "00014f" + "01" + "0000" + "00016e" + "0000" + "00"))
        }
        assertThrows(LinkDecodeException::class.java) { LinkPayloads.decodeShoppingTick(LinkFixtures.unhex("0000016b0d65bd")) }
    }

    @Test fun `more than 200 lines or an 81-byte string is refused on the way in`() {
        val tooLong = "00000001" + "01" + "0051" + "61".repeat(81) + "00014f" + "00"
        assertThrows(LinkDecodeException::class.java) { LinkPayloads.decodeShoppingList(LinkFixtures.unhex(tooLong)) }
        val oneLine = "00016b" + "00016e" + "0000" + "00"
        val twoHundredOne = "00000001" + "02" +
            "00016f" + "00014f" + "c8" + oneLine.repeat(200) +
            "000170" + "000150" + "01" + oneLine
        assertThrows(LinkDecodeException::class.java) { LinkPayloads.decodeShoppingList(LinkFixtures.unhex(twoHundredOne)) }
    }

    // ---- the session rules ------------------------------------------------------------------------

    @Test fun `the phone pushes, the watch ticks, each hears the other`() {
        val (phone, watch) = linked()
        assertTrue(phone.supportsShoppingList)
        assertTrue(watch.supportsShoppingList)

        val push = phone.pushShoppingList(LinkFixtures.shoppingList)!!
        assertEquals(MessageType.SHOPPING_LIST_PUSHED, push.known)
        assertEquals(listOf(LinkEvent.ShoppingListReceived(LinkFixtures.shoppingList)), watch.receive(push).events)

        val tick = watch.sendShoppingTick(LinkFixtures.shoppingTick)!!
        assertEquals(MessageType.SHOPPING_TICK, tick.known)
        assertEquals(listOf(LinkEvent.ShoppingTickReceived(LinkFixtures.shoppingTick)), phone.receive(tick).events)
    }

    @Test fun `only the phone may push and only the watch may tick`() {
        val (phone, watch) = linked()
        assertThrows(IllegalStateException::class.java) { watch.pushShoppingList(LinkFixtures.shoppingList) }
        assertThrows(IllegalStateException::class.java) { phone.sendShoppingTick(LinkFixtures.shoppingTick) }
        val listAtPhone = phone.receive(LinkMessage(MessageType.SHOPPING_LIST_PUSHED, LinkPayloads.encodeShoppingList(LinkFixtures.shoppingList)))
        assertEquals(LinkError.UNEXPECTED_MESSAGE, LinkPayloads.decodeError(listAtPhone.send.single().payload).error)
        assertTrue(listAtPhone.events.isEmpty())
        assertEquals(LinkState.READY, phone.state)
        val tickAtWatch = watch.receive(LinkMessage(MessageType.SHOPPING_TICK, LinkPayloads.encodeShoppingTick(LinkFixtures.shoppingTick)))
        assertEquals(LinkError.UNEXPECTED_MESSAGE, LinkPayloads.decodeError(tickAtWatch.send.single().payload).error)
    }

    @Test fun `nothing about the list is accepted before the link is paired`() {
        val watch = LinkSession(LinkRole.PERIPHERAL, "Galaxy Watch6", watchNonce)
        watch.start()
        val reaction = watch.receive(LinkMessage(MessageType.SHOPPING_LIST_PUSHED, LinkPayloads.encodeShoppingList(LinkFixtures.shoppingList)))
        assertEquals(LinkError.NOT_PAIRED, LinkPayloads.decodeError(reaction.send.single().payload).error)
        assertTrue(reaction.events.isEmpty())
    }

    @Test fun `anOlderPeerGetsNoShoppingList`() {
        val phone = phoneBelow(watchMax = 5)
        assertFalse(phone.supportsShoppingList)
        assertNull(phone.pushShoppingList(LinkFixtures.shoppingList))

        val watch = watchBelow(peerMax = 5)
        assertFalse(watch.supportsShoppingList)
        assertNull(watch.sendShoppingTick(LinkFixtures.shoppingTick))

        // And on a link settled at 5, both opcodes are unknown, as they are to a version-5 build.
        val list = watch.receive(LinkMessage(MessageType.SHOPPING_LIST_PUSHED, LinkPayloads.encodeShoppingList(LinkFixtures.shoppingList)))
        assertEquals(LinkError.UNKNOWN_TYPE, LinkPayloads.decodeError(list.send.single().payload).error)
        assertTrue(list.events.isEmpty())
        val tick = phone.receive(LinkMessage(MessageType.SHOPPING_TICK, LinkPayloads.encodeShoppingTick(LinkFixtures.shoppingTick)))
        assertEquals(LinkError.UNKNOWN_TYPE, LinkPayloads.decodeError(tick.send.single().payload).error)
        assertEquals(LinkState.READY, watch.state)
        assertEquals(LinkState.READY, phone.state)
        listOf(0x14, 0x24).forEach { assertNull(MessageType.from(it, version = 5)) }
    }

    @Test fun `a garbled list is refused without ending a working link`() {
        val (_, watch) = linked()
        val reaction = watch.receive(LinkMessage(MessageType.SHOPPING_LIST_PUSHED, byteArrayOf(0, 0, 1)))
        assertEquals(LinkError.MALFORMED_FRAME, LinkPayloads.decodeError(reaction.send.single().payload).error)
        assertEquals(LinkState.READY, watch.state)
    }
}
