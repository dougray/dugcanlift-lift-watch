package com.dugcanlift.liftkit.link

/**
 * LIFT Link — the direct Bluetooth LE channel between LIFT Android (phone) and the LIFT Wear OS
 * watch. See `docs/LINK-PROTOCOL.md` for the full specification; this file is the normative list
 * of constants that document quotes.
 *
 * SHARED SOURCE. Every file in this package is byte-identical in two repositories:
 *
 *   canonical  dugcanlift-lift-watch : android/liftkit/src/main/kotlin/com/dugcanlift/liftkit/link/
 *   mirror     dugcanlift-lift       : link/src/main/kotlin/com/dugcanlift/liftkit/link/
 *
 * Change the canonical copy and copy it across; never edit only one. `LinkWireFixtureTest` in each
 * repo encodes the same canonical objects and asserts the bytes equal `fixtures/link-wire.txt`,
 * which is the same file in both — so a copy that drifts fails its own repo's tests rather than
 * producing a link that half works. The long-term home is `dugcanlift-kit-android`'s `:liftcore`,
 * which both apps already depend on; moving it there is a follow-up, and until then the fixture is
 * what keeps the two honest.
 *
 * Nothing in this package imports anything from Android, and nothing imports a JSON library: the
 * wire is bytes with explicit presence bits, so an absent field is physically absent rather than a
 * sentinel that some later reader turns into a zero.
 */
object LinkProtocol {
    /**
     * The version this build speaks, and the oldest it can still talk to.
     *
     * **Byte 0 of every frame is the version, and version 1's header shape is frozen for ever.**
     * That is the whole point of putting it first: a build that only knows version 1 can always
     * read byte 0 of anything that arrives, recognise a version it does not know, and refuse
     * politely instead of parsing a later layout as if it were this one. A version bump that
     * changes the header is therefore legal, because no old reader will ever get past byte 0.
     */
    const val VERSION = 6
    const val MIN_SUPPORTED_VERSION = 1

    /**
     * What version 2 added, and nothing else: a coach's sides on a plan — `eachSide` on an exercise
     * and a named `side` on a prescribed set (PLAN-FORMAT.md "Sides"). Both are presence bits in
     * masks version 1 already reserved, so **a plan with no sides encodes to exactly version 1's
     * bytes** and `fixtures/link-wire.txt`'s `plan` line does not move.
     *
     * A version-1 reader would refuse those bits outright rather than ignore them — every decoder
     * here is strict on purpose — so [LinkSession.pushPlan] strips sides when the link settled on
     * version 1, and frames are written at the **negotiated** version (see [LinkCodec.version]).
     * That is what makes a version-2 phone and a version-1 watch a working link that is missing one
     * label, instead of two devices refusing to speak.
     */
    const val VERSION_WITH_PLAN_SIDES = 2

    /**
     * What version 3 added, and nothing else: a coach's set types on a plan — a superset or circuit
     * `group` on an exercise and a drop or rest-pause `kind` on a prescribed set (PLAN-FORMAT.md
     * "Set types"). Both are presence bits in masks version 2 still reserved (`0x10` on the exercise,
     * `0x20` on the prescribed set), so **a plan with no set types encodes to exactly version 2's
     * bytes**, and [LinkSession.pushPlan] strips them on a link that settled below 3, as it strips
     * sides below 2.
     *
     * Heart rate per set (the LIFT superproject's build plan, item 16) was drafted as "version 3"
     * before this existed; it became version 4, on the logged-set mask this version does not touch.
     */
    const val VERSION_WITH_SET_TYPES = 3

    /**
     * What version 4 added, and nothing else: heart rate, on what the watch sends home. A logged set
     * carries the highest bpm the watch measured around it in the logged-set mask's spare bit `0x40`,
     * one byte; a `SESSION_FINISHED` may end with one more mask byte for the session's average and
     * maximum, one byte each. Both are absent rather than zero when nothing was measured, so **a
     * session with no heart rate encodes to exactly version 3's bytes**.
     *
     * A version-3 phone would refuse the bit, and the trailing byte, outright, so
     * [LinkSession.finishSession] and [LinkSession.reportSet] strip heart rate on a link that settled
     * below 4 — a v3 phone still gets the whole session, with no heart rate. Losing a heart rate must
     * never cost the session.
     */
    const val VERSION_WITH_HEART_RATE = 4

    /**
     * What version 5 added, and nothing else: heart rate during a run. Three messages and no change to
     * any payload that existed — `RUN_HR_START` and `RUN_HR_STOP` from the phone (empty), and `RUN_HR`
     * from the watch (a `u16` bpm, a `u32` of seconds since the epoch, big-endian). Nothing in a plan,
     * a set or a session moved a byte, so every earlier fixture line is unchanged.
     *
     * A version-4 build has never heard of these opcodes and answers one `UNKNOWN_TYPE` with the link
     * left up, so nothing is stripped for it as with the earlier bumps: **a phone must simply not send
     * them to a link that settled below 5** ([LinkSession.supportsRunHeartRate]), and must not list
     * such a watch as a source of run heart rate.
     */
    const val VERSION_WITH_RUN_HEART_RATE = 5

    /**
     * What version 6 added, and nothing else: the shopping list on the watch. Two messages and no
     * change to any payload that existed -- `SHOPPING_LIST_PUSHED` from the phone (the list the
     * phone's own Shopping screen shows, by aisle, as a [ShoppingSnapshot]) and `SHOPPING_TICK` from
     * the watch (one line ticked or unticked, as a [ShoppingTick]). Every earlier fixture line is
     * unchanged.
     *
     * As with version 5, a version-5 build answers either opcode `UNKNOWN_TYPE` with the link left
     * up, so nothing is stripped: [LinkSession.pushShoppingList] and [LinkSession.sendShoppingTick]
     * return `null` on a link that settled below 6 ([LinkSession.supportsShoppingList]).
     */
    const val VERSION_WITH_SHOPPING_LIST = 6

    /**
     * An [MessageType.ERROR] is always sent at version 1, whatever version the link settled on,
     * for the same reason: version 1 is the one frame shape every build that has ever existed can
     * parse, so a refusal is always legible to the peer being refused.
     */
    const val ERROR_VERSION = 1

    /** 128-bit UUIDs, generated once and fixed. The service is what the watch advertises. */
    const val SERVICE_UUID = "6f1e2d40-9c3b-4a51-8f7a-2b5d1c0e7a10"

    /** Central → peripheral. Write with response: the response is the flow control. */
    const val RX_CHARACTERISTIC_UUID = "6f1e2d41-9c3b-4a51-8f7a-2b5d1c0e7a10"

    /** Peripheral → central, by notification. */
    const val TX_CHARACTERISTIC_UUID = "6f1e2d42-9c3b-4a51-8f7a-2b5d1c0e7a10"

    /** The Bluetooth SIG's Client Characteristic Configuration descriptor, for enabling notifies. */
    const val CCCD_UUID = "00002902-0000-1000-8000-00805f9b34fb"

    /**
     * Requested ATT MTU. 247 is what both Android peers will usually agree, leaving 244 bytes of
     * ATT payload; the code never assumes it got it, because the guaranteed floor is 23 (20 bytes
     * of payload, 12 after this protocol's header) and fragmentation covers the difference.
     */
    const val REQUESTED_MTU = 247

    /** Bytes of ATT overhead on a write or a notification, subtracted from the negotiated MTU. */
    const val ATT_OVERHEAD = 3

    /** Usable frame bytes for a negotiated [mtu]. Never returns less than the BLE floor allows. */
    fun frameBudget(mtu: Int): Int = (mtu - ATT_OVERHEAD).coerceAtLeast(23 - ATT_OVERHEAD)
}

/**
 * Message opcodes. The names mirror `shared/contracts/workout-sync.schema.json`'s envelope events
 * wherever an event means the same thing, so the Apple and Wear channels stay legible to each
 * other: [PLAN_PUSHED], [PLAN_REQUEST], [SET_LOGGED] and [SESSION_FINISHED] are those events, and
 * [ACK] is the schema's `WORKOUT_SYNC_ACK`. The handshake types have no envelope equivalent
 * because WatchConnectivity does its own pairing and this link has to do its own.
 */
enum class MessageType(val code: Int, val since: Int = 1) {
    HELLO(0x01),
    HELLO_ACK(0x02),
    PAIR_CONFIRM(0x03),
    PAIR_RESULT(0x04),
    PLAN_PUSHED(0x10),
    PLAN_REQUEST(0x11),

    /** Phone → watch, empty: start measuring heart rate for a run (version 5). */
    RUN_HR_START(0x12, since = LinkProtocol.VERSION_WITH_RUN_HEART_RATE),

    /** Phone → watch, empty: stop measuring (version 5). */
    RUN_HR_STOP(0x13, since = LinkProtocol.VERSION_WITH_RUN_HEART_RATE),

    /** Phone → watch: the shopping list, a [ShoppingSnapshot] (version 6). */
    SHOPPING_LIST_PUSHED(0x14, since = LinkProtocol.VERSION_WITH_SHOPPING_LIST),
    SET_LOGGED(0x20),
    SESSION_FINISHED(0x21),

    /** Watch → phone: one reading, `u16` bpm then `u32` epoch seconds (version 5). */
    RUN_HR(0x22, since = LinkProtocol.VERSION_WITH_RUN_HEART_RATE),

    /** Watch → phone: one line ticked or unticked, a [ShoppingTick] (version 6). */
    SHOPPING_TICK(0x24, since = LinkProtocol.VERSION_WITH_SHOPPING_LIST),
    ACK(0x30),
    ERROR(0x3F);

    companion object {
        private val byCode = entries.associateBy { it.code }

        /** null for an opcode this build does not know — which is refused, never guessed at. */
        fun from(code: Int): MessageType? = byCode[code]

        /**
         * What a link settled on [version] knows: an opcode added later is unknown there, exactly as
         * it is to a build that predates it, so a v5 build on a v4 link refuses `0x22` the way the v4
         * build would have.
         */
        fun from(code: Int, version: Int): MessageType? = byCode[code]?.takeIf { it.since <= version }
    }
}

/** Why a peer refused something. Carried by [MessageType.ERROR] with optional free text. */
enum class LinkError(val code: Int) {
    UNSUPPORTED_VERSION(1),
    MALFORMED_FRAME(2),
    NOT_PAIRED(3),
    UNEXPECTED_MESSAGE(4),
    PAYLOAD_TOO_LARGE(5),
    UNKNOWN_TYPE(6),
    PAIRING_REJECTED(7);

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun from(code: Int): LinkError? = byCode[code]
    }
}

/**
 * What a receiver did with something it stored, mirroring the reconciliation outcomes
 * `docs/ARCHITECTURE.md` already defines for the Apple side, so both channels acknowledge in the
 * same words.
 */
enum class AckOutcome(val code: Int) {
    INSERTED(0), ACCEPTED(1), IGNORED(2), IDEMPOTENT(3);

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun from(code: Int): AckOutcome? = byCode[code]
    }
}
