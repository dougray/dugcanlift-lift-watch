# LIFT Link — the Wear OS ↔ LIFT Android channel

Version 6, and it still speaks versions 1 through 5. A direct Bluetooth LE channel between LIFT Android (the phone) and the LIFT Wear OS
watch, so the phone can push the day's workout to the wrist and the wrist can send back what was
actually lifted.

## Why it exists

The Apple side already has a phone transport: `WCSession`, with the wire contract in
`lift-ios`'s `Watch/contracts/workout-sync.schema.json`. The Wear app has none, on purpose — the Wearable Data
Layer needs Google Play Services on **both** ends, LIFT Android carries none by policy, and the
Wear app has no `INTERNET` permission at all. That is why it exports by QR code today.

The alternatives were: adopt Play Services (reversing a deliberate decision on two apps), or write
a direct channel. This is the direct channel. **Nothing here adds Play Services or an internet
permission to either app, and `PhoneLinkManifestTest` fails if anything ever does.**

**With no phone, nothing changes.** The watch logs food, retains it, and exports by QR exactly as
before. The radio is only on while the LIFT app is open, and only when the user has paired or is
pairing.

## Where the code is

The framing, the payload codec, the pairing-code derivation and the state machine are plain Kotlin
with no Android imports and no JSON library, in

```
android/liftkit/src/main/kotlin/com/dugcanlift/liftkit/link/
```

and **byte-identically** in the phone repo at `link/src/main/kotlin/com/dugcanlift/liftkit/link/`.
Two repositories, one implementation, copied. The long-term home is `dugcanlift-kit-android`'s
`:liftcore`, which both apps already depend on; until then `fixtures/link-wire.txt` — the same file
in both repos — is what keeps the copies honest: each repo's `LinkWireFixtureTest` encodes the same
canonical objects and asserts the same bytes, so a copy that drifts fails in the repo where it
drifted rather than in a gym.

Only the radio is platform code: `android/wear/…/PhoneLinkPeripheral.kt` here, and
`app/…/watchlink/WatchLinkTransport.kt` on the phone.

## Roles: the watch advertises, the phone scans

**The watch is the GATT peripheral. The phone is the central.**

- **Choosing needs a list, and a list comes from scanning.** The phone has the screen that can show
  two watches by name with signal strength and let a person pick one. A watch cannot usefully
  present a list of phones.
- **Bonding is the central's to start.** Android's pairing flow is initiated by the connecting
  side, and a system pairing dialog belongs on the device the user is already holding for setup.
- **Reconnecting needs no scan.** Afterwards the phone connects to the remembered address with
  `autoConnect = true`, a pending connection the stack completes as soon as the watch advertises
  again. Nothing scans for the life of the pairing — which is also why the watch asks for
  `BLUETOOTH_ADVERTISE` and `BLUETOOTH_CONNECT` and never `BLUETOOTH_SCAN`.
- **The watch's radio stays off when LIFT is closed.** A peripheral is only reachable while it
  advertises, so this is the honest knob for battery: the watch advertises while the Phone screen
  is open, or while the app is in the foreground with a phone already remembered. Holding the link
  through a whole guided session with the screen off will need a `connectedDevice` foreground
  service, and that belongs with the guided session.

### GATT layout

| | UUID | Properties | Permissions |
|---|---|---|---|
| Service | `6f1e2d40-9c3b-4a51-8f7a-2b5d1c0e7a10` | primary | — |
| RX (central → peripheral) | `6f1e2d41-…` | `WRITE` | `WRITE_ENCRYPTED` |
| TX (peripheral → central) | `6f1e2d42-…` | `NOTIFY` | `READ_ENCRYPTED` |
| CCCD | `00002902-…` | — | `READ_ENCRYPTED`, `WRITE_ENCRYPTED` |

One command channel, two characteristics because BLE is directional. Writes are
write-with-response, which is also the flow control: the response is what says the previous frame
landed. Notifications go one at a time, waiting for `onNotificationSent`, because a second
notification before that one is silently dropped by the stack.

The service UUID is in the advertisement (18 of its 31 bytes); the device name is in the scan
response, so the stack does not truncate it.

### Bonding and encryption

Both characteristics are declared **encrypted**. An unbonded central's first write is refused by
the stack with an authentication error, which is what starts pairing; on Android the central
usually has to retry that write once the bond completes, and `WatchLinkTransport` does.

`PhoneLinkPeripheral.onCharacteristicWriteRequest` **also** refuses a device whose
`bondState != BOND_BONDED`, with `GATT_INSUFFICIENT_AUTHENTICATION`. That is deliberate belt and
braces: this channel carries a training log and a bodyweight, and "an unbonded read must not be
possible" is not something to leave resting on one constant being right.

And a third layer, in the protocol itself: `LinkSession` refuses every data message with
`NOT_PAIRED` until the handshake has completed, so even a bonded peer that skipped the handshake
gets nothing.

### The confirmation code

Bonding proves the link is encrypted. It does not prove you bonded the watch you meant to, which
matters in a gym with two of them on a bench. So:

1. The central sends `HELLO` with 8 random bytes.
2. The peripheral answers `HELLO_ACK` with 8 random bytes of its own.
3. Both ends compute `SHA-256(lower ‖ higher)` of the two nonces, ordered so each end gets the same
   answer, and take the first four bytes modulo 1 000 000 — **six digits, shown on both screens.**
4. The phone's user confirms (`PAIR_CONFIRM`); the watch's user accepts (`PAIR_RESULT`). **Both**,
   in either order. Either refusal ends it and nothing is remembered.

The code is never transmitted. A device showing the right number is a device that took part in this
handshake, and the number is fresh every time, so last week's proves nothing.

Afterwards each end remembers the other's address. A remembered peer skips steps 3 and 4 entirely
and goes straight to ready — nobody taps anything to reconnect.

## Framing

Fixed 8-byte header, big-endian, then this frame's slice of the payload.

```
 offset size  field
 0      1     version   protocol version of this frame
 1      1     type      opcode
 2      1     flags     bit 0 FIRST, bit 1 LAST, bits 2-7 reserved, must be zero
 3      1     seq       message sequence, 0..255 wrapping; every frame of one message shares it
 4      2     length    payload bytes in THIS frame
 6      2     crc       CRC-16/CCITT-FALSE over bytes 0..5 and the payload
 8      N     payload
```

**Byte 0 is the version, and version 1's header shape is frozen for ever.** That is the point of
putting it first: any build, however old, can read byte 0 of anything that arrives, recognise a
version it does not know, and refuse politely rather than parse a later layout as if it were this
one. A future version may change the rest of the header freely, because no old reader will get past
byte 0 — and an `ERROR` is always sent at version 1, so a refusal is legible to the peer being
refused.

The CRC is not there because BLE is lossy; the link layer already checks that. It is there because
a truncated or concatenated write is a failure an ATT stack *can* hand up, and a length field alone
would let a short frame read past its end.

A message longer than one frame is split across frames sharing a `seq`, the first flagged FIRST and
the last flagged LAST. The channel carries one message at a time in each direction, which is what
makes a single reassembly buffer correct. Reassembly is bounded at 64 KiB and refuses rather than
truncates. A continuation with no start, a continuation of a different message, a bad CRC, a
reserved flag bit — all refused, none guessed at.

At the 23-byte MTU every BLE device must accept, that is 12 bytes of payload per write. The link
requests MTU 247 and usually gets it (244 usable, 236 of payload), but nothing assumes it: the
budget starts at the floor and is raised only when `onMtuChanged` says so.

## Messages

Opcodes mirror `workout-sync.schema.json`'s envelope events wherever an event means the same
thing, so the Apple and Wear channels stay legible to each other.

| Code | Name | Direction | Schema equivalent |
|---|---|---|---|
| `0x01` | `HELLO` | phone → watch | — |
| `0x02` | `HELLO_ACK` | watch → phone | — |
| `0x03` | `PAIR_CONFIRM` | phone → watch | — |
| `0x04` | `PAIR_RESULT` | watch → phone | — |
| `0x10` | `PLAN_PUSHED` | phone → watch | `PLAN_PUSHED` |
| `0x11` | `PLAN_REQUEST` | watch → phone | `PLAN_REQUEST` |
| `0x12` | `RUN_HR_START` | phone → watch | — (version 5) |
| `0x13` | `RUN_HR_STOP` | phone → watch | — (version 5) |
| `0x14` | `SHOPPING_LIST_PUSHED` | phone → watch | `SHOPPING_LIST_PUSHED` (version 6) |
| `0x20` | `SET_LOGGED` | watch → phone | `SET_LOGGED` |
| `0x21` | `SESSION_FINISHED` | watch → phone | `SESSION_FINISHED` |
| `0x22` | `RUN_HR` | watch → phone | — (version 5) |
| `0x24` | `SHOPPING_TICK` | watch → phone | `SHOPPING_TICK` (version 6) |
| `0x30` | `ACK` | either | `WORKOUT_SYNC_ACK` |
| `0x3F` | `ERROR` | either | — |

An opcode this build has never heard of gets an `ERROR` with `UNKNOWN_TYPE` and **the link stays
up**, the same way the schema has a receiver ignore an event it does not know rather than fail. A
version disagreement, or a message out of order during the handshake, does end the link: there is
nothing else to say.

`ACK` carries what was *stored* — the id, the revision and one of `INSERTED` / `ACCEPTED` /
`IGNORED` / `IDEMPOTENT` — rather than which frame carried it, because reconciliation clears an
outbox entry by id and revision and a frame number means nothing a week later. Those four outcomes
are `ARCHITECTURE.md`'s, unchanged, so both channels acknowledge in the same words.

## Payloads

Binary, with **presence bits**, and no JSON.

That is not a performance choice. `workout-sync.schema.json`, PLAN-FORMAT and this app all say the
same thing about a prescription: **every field is optional, `[null, 5]` means "five reps, you pick
the weight", and blank must never render as zero.** A presence bit makes an absent field
*physically absent* — there is no zero on the wire for a later reader to mistake for a number. A
set that prescribes nothing at all is one byte: `0x00`.

`LinkPayloadsTest` pins this directly, including that adding `reps` to an empty set grows the
payload by exactly the two bytes of the reps and nothing else.

Every decoder is strict. A reserved presence bit, a reps of zero, an RPE outside 1–10, a revision
of zero, or a single trailing byte is refused with an `ERROR`, never tidied up.

### Units on the wire

- **Weights are kilograms**, as the schema's `weightKg` is, carried as **whole grams in a uint32**.
  An integer has one representation on both ends; a float has two roundings and a platform's
  opinion about which. LIFT Android stores **pounds** and converts at its own mapping layer — a
  missing conversion there is silent and 2.2× wrong, which is why `WatchPlanMapperTest` pins it.
- **RPE** is tenths, 10–100, so 8.5 survives.
- **Distance** is centimetres in a uint32; **duration** is seconds.
- **Days** are `yyyy-MM-dd`, local, like every day key in LIFT.
- **Side** is SHARE-FORMAT's flags codes — 1 left, 2 right — and **absent means both**. There is
  deliberately no "both" value to write by accident.

### Version 2: a coach's sides

Version 2 added two fields to `PLAN_PUSHED` and nothing else:

- **`eachSide` on an exercise** — every prescribed set is done on both sides (PLAN-FORMAT.md
  "Sides", `b: 1`). "3 × 8 each side" stays three prescribed rows and is six sets, three a side.
- **a named `side` on a prescribed set** — one set for one limb, the set tuple's sixth position.
  Legal whether or not its exercise is each-side, where it means that set alone is single-limb.

Both are **presence bits in masks version 1 already reserved** (`0x08` on the exercise mask, `0x10`
on the prescribed-set mask), so **a plan that says nothing about sides encodes to exactly the bytes
version 1 wrote** and the `plan` line of `fixtures/link-wire.txt` did not move. `eachSide` is a bit
with no bytes behind it — the bit *is* the value, and `false` writes nothing at all.

Two things make this a version a version-1 peer can still be talked to, rather than a break:

1. **Frames go out at the negotiated version, not at this build's newest** (`LinkCodec.version`,
   which starts at `MIN_SUPPORTED_VERSION` and is raised once the handshake has settled). Otherwise a
   version-2 build would write `02` in byte 0 of its own HELLO and a version-1 peer would refuse the
   handshake itself — the version range in `HELLO` would never get a chance to mean anything. An
   `ERROR` still always goes at version 1, as this document has always said.
2. **`LinkSession.pushPlan` strips the sides when the link settled on version 1.** Losing a label
   costs a lifter a letter beside a number; losing the frame costs them the whole workout.

So: a version-2 phone and a version-1 watch get a working link with no side markers, and two
version-2 builds get the sides. `LinkPlanSidesTest` (shared, in both repos) pins all of it, including
that stripping a sided plan gives byte for byte what a plan without sides gives.

**Not in version 2:** duration and distance on a prescription, and per-set `restSeconds` beyond what
version 1 already carried. A conditioning piece prescribed by time still reaches the watch as a set
with no numbers.

### Version 3: a coach's set types

Version 3 added two fields to `PLAN_PUSHED` and nothing else (PLAN-FORMAT.md "Set types"):

- **`group` on an exercise** — exercise mask bit `0x10`, then a `u16` group number, written after
  the note and before the set count. Adjacent exercises sharing a number are one superset (two) or
  circuit (three or more), trained round by round. **Adjacency makes the group, not the number**:
  the encoder writes the runs renumbered 1, 2, 3… in order of appearance and writes **nothing** for
  a group of one; the decoder applies the same rule, and reads a `0` as not grouped.
- **`kind` on a prescribed set** — prescribed-set mask bit `0x20`, then one byte after the side:
  `1` drop, `2` rest-pause, PLAN-FORMAT's own value in flags bits 3-4. **An exercise's first set is
  always straight**: it is never written with a kind and a kind there is read as straight. A kind
  code this build does not know reads as straight too, as PLAN-FORMAT reads a `3`; the presence
  bits themselves stay strict like every other.

Both are presence bits in masks versions 1 and 2 reserved, so **a plan with no set types encodes to
exactly version 2's bytes** and every earlier fixture line is unchanged. As with sides,
`LinkSession.pushPlan` strips them on a link that settled below 3 (`Plan.withoutSetTypes`): a
version-2 watch gets the exercises in the coach's order and the drop set as an ordinary set with
the right numbers, which is PLAN-FORMAT's own reading for an old decoder. `LinkPlanSetTypesTest`
(shared) pins it, and `fixtures/link-wire.txt` gained `plan.setTypes` and `frame.planRequestV3`.

Example — PLAN-FORMAT's own superset of bench and rows, with a drop set on the pushdown:

```
exercise "Dumbbell Bench Press"  mask 11 = equipment | group   … 0001 (group 1) 0002 sets
  set  02 000a                   reps 10
  set  02 000a                   reps 10
exercise "Seated Cable Row"      mask 11 … 0001 (group 1) 0001 sets
  set  02 000c                   reps 12
exercise "Triceps Pushdown"      mask 01 … 0003 sets
  set  03 00007530 000c          30 kg x 12
  set  22 000a 01                reps 10, kind 1 (drop)
  set  32 000a 01 01             reps 10, side 1 (left), kind 1 (drop)
```

Heart rate per set, drafted as "version 3" in the LIFT superproject's build plan before this
existed, became version 4, on the logged-set mask this version does not touch.

### Version 4: heart rate

Version 4 added heart rate to what the watch sends home, and nothing else (the LIFT superproject's
build plan, item 16, "Heart rate per set"):

- **`maxBpm` on a logged set** — logged-set mask bit `0x40`, the one bit versions 1-3 left spare,
  then one byte after the distance: the highest heart rate the watch measured around that set, in
  whole bpm, `1`-`255`. The same encoding serves `SET_LOGGED` and `SESSION_FINISHED`, as every
  logged-set field does.
- **The session's average and maximum** — a `SESSION_FINISHED` may end with one more mask byte
  after its last exercise: `0x01` average, `0x02` maximum, `0xFC` reserved, then the average and
  the maximum in that order, one byte each, whole bpm. **The trailer is written only when the
  session has a heart rate at all**; a mask of `0x00` is never written and is refused, so a session
  with no heart rate has one encoding, and it is version 3's.

**Zero is never a heart rate.** A `0` bpm byte is refused on the way in, and on the way out a heart
rate the byte cannot carry (zero, negative, over 255) is **left off rather than refused** — the one
field here treated that way, because a heart rate is the one thing on this wire whose loss costs
nothing, and a sensor's odd number must never be what stops a session reaching the phone.

Both additions are absent rather than zero when nothing was measured, so **a session with no heart
rate encodes to exactly version 3's bytes** and the `session` line of `fixtures/link-wire.txt` did
not move. A version-3 phone would refuse the bit and the trailing byte outright, so
`LinkSession.finishSession` and `LinkSession.reportSet` strip heart rate on a link that settled below
4 (`FinishedSession.withoutHeartRate`): a version-3 phone still gets the whole session, with every
set's numbers and no heart rate. The outbox keeps the whole session and is stripped at each send, so
a watch that later meets an updated phone sends it the figures. `LinkHeartRateTest` (shared) pins
it, and `fixtures/link-wire.txt` gained `session.heartRate` and `frame.planRequestV4`.

Example — `fixtures/link-wire.txt`'s `session.heartRate`, from the first set on:

```
set  47 000147cb 0005 50 8e      83.915 kg x 5 @8, max 142 bpm
set  02 0005                     reps 5, nothing measured
…
set  4b 00009c40 0008 01 83      40 kg x 8, side 1 (left), max 131 bpm
set  4b 00009c40 0008 02 81      40 kg x 8, side 2 (right), max 129 bpm
     03 76 9c                    session: average 118, max 156
```

The window rule that produces a set's figure lives on the watch, not on the wire (`liftkit`'s
`HeartRatePerSet`), and the phone stores what arrives. No phone reads heart rate, and none of it
reaches a coach: SHARE-FORMAT carries no heart rate.

### Version 5: heart rate during a run

Version 5 added three messages and changed no payload that existed, so **every earlier fixture
line is unchanged** and a version-4 build's bytes are exactly what they were:

- **`RUN_HR_START` (`0x12`), phone → watch, empty payload.** Start measuring heart rate for a run.
  It is also the refresh: the phone sends it again while the run goes on (at least every two
  minutes), and **a START that arrives while the watch is already measuring starts nothing new**,
  it only says the phone is still there.
- **`RUN_HR_STOP` (`0x13`), phone → watch, empty payload.** Stop. Idempotent: a STOP with nothing
  running is nothing.
- **`RUN_HR` (`0x22`), watch → phone.** One reading: a **`u16` bpm, then a `u32` seconds since the
  epoch, big-endian** like the 8-byte header and every other number on this link.

```
RUN_HR  142 bpm at 1_762_800_000 s
  00 8e          bpm 142
  69 12 31 80    1762800000 seconds since the epoch
frame (version 5, FIRST|LAST, seq 0):  05 22 03 00 00 06 5d 89  00 8e 69 12 31 80
```

**The time is a `u32`, so a reading timed past 0xFFFFFFFF (the year 2106) cannot be sent and is dropped** rather than wrapped or clamped.

**Zero is never a heart rate.** A `0` bpm is refused on the way in (`MALFORMED_FRAME`, the link stays
up) and the watch never sends one: a sensor reporting nothing is no reading. Sending is at most one
reading every 5 seconds; the phone also draws its own conclusion about a source gone quiet (no
reading for 10 seconds hides the number), which is the phone's rule, not this document's.

**What the watch does with them** (`RunHeartRateMode`, `PhoneLinkPeripheral`): a START starts a
Health Services `RUNNING` exercise with GPS off and heart rate as its only data type, and the
readings go to the phone as `RUN_HR`. It **refuses** — does nothing — when the watch is already in an
exercise of its own (a lifting session, or another app's), when the heart-rate permission is not
granted, or when Health Services will not start one; and it never ends an exercise it did not start.
It ends its own on `RUN_HR_STOP`, on **link loss**, and **when nothing has been heard from the phone
for five minutes**, so a phone that vanished never leaves an exercise draining the battery. It checks
the exercise is a `RUNNING` one before ending anything, shares one lock with the lifting session's
own heart-rate exercise so the two can never interleave, and **adopts** a `RUNNING` exercise a killed
process left behind (or ends it if no `RUN_HR_START` comes within five minutes of launch). Nothing
about the run is kept on the watch: no reading is written down.

**An older peer.** A version-4 build has never heard of these opcodes and answers each with
`UNKNOWN_TYPE`, leaving the link up, as it does any opcode it does not know. A version-5 build on a
link that settled below 5 does the same for them (`MessageType.since`), and **does not send them**:
`LinkSession.startRunHeartRate` / `stopRunHeartRate` / `reportRunHeartRate` return `null`, and a phone
must not list a watch that settled below 5 as a source of run heart rate. There is nothing to strip,
because nothing existing grew. `LinkRunHeartRateTest` (shared) pins it, and `fixtures/link-wire.txt`
gained `runHeartRate`, `frame.runHeartRate`, `frame.runHeartRateStart`, `frame.runHeartRateStop` and
`frame.planRequestV5`.

### Version 6: the shopping list

Version 6 added two messages and changed no payload that existed, so **every earlier fixture line is
unchanged** and a version-5 build's bytes are exactly what they were. The watch shows the phone's
shopping list and ticks it; it never adds, renames or removes a line, and it never carries the aisle
table. The phone is the only place the list is built (the LIFT superproject's ReciMe plans,
`2026-11-12-recime-4-watch-shopping-list.md` as amended by `2026-11-30-recime-features.md`).

- **`SHOPPING_LIST_PUSHED` (`0x14`), phone → watch.** Every row the phone's Shopping screen shows,
  derived from the plan and added by hand, **always grouped by aisle** in the phone's aisle order
  whatever its "Group by aisle" switch says, with no empty aisle. Sent on every settle of the link and
  whenever the list, a tick, a note or an added line changes.
- **`SHOPPING_TICK` (`0x24`), watch → phone.** One line ticked or unticked, and when. The phone applies
  it as the person's own tick only when it is newer than the phone's own last change to that key, then
  pushes the list again; a tick for a key no longer on the list is dropped. That rule is the phone's,
  not the wire's.

```
SHOPPING_LIST_PUSHED
  u32  generatedAt        seconds since the epoch, when the phone built it
  u8   sectionCount
  per section:
    str  aisle            produce, meat, dairy, bakery, frozen, canned, pantry, spices, drinks, other
    str  heading          the phone's words: "Produce", "Canned & jarred", ...
    u8   lineCount        at least 1: an aisle with nothing in it is not sent
    per line:
      str  key            the phone's tick key: a derived line's key, or added:<lowercase id>
      str  name
      str  amounts        the text the phone row shows under the name; empty, never absent
      u8   flags          bit 0 ticked, bit 1 has a note, bits 2-7 reserved and refused
      str  note           only when bit 1

SHOPPING_TICK
  str  key                as the snapshot carried it
  u8   ticked             0 or 1, anything else refused
  u32  at                 seconds since the epoch
```

A `str` is the `u16` byte length and UTF-8 every payload here uses, big-endian like every number.

**Caps, so a list always fits one message.** At most **200 lines**; every string at most **80 UTF-8
bytes**, cut on a code-point boundary and never through a character; and lines come off the end until
the whole payload is within the 64 KiB reassembly bound (about 130 lines at the very worst, every
string full and every line with a note; a real list is far under it). `LinkPayloads.encodeShoppingList`
caps through `ShoppingSnapshot.capped()` itself, so no call site can send an uncapped list. A blank
note is sent as none, and a line with no key is not sent: the watch could never tick it back. The
decoder refuses what the encoder never writes: more than 200 lines, an 81-byte string, an aisle with
no lines, a line with no key, a flagged note that is empty, a reserved flag bit, a trailing byte.

**A cut key is still the line's key.** A derived key longer than 80 bytes reaches the watch cut, and a
tick names it cut. The phone matches a tick against `ShoppingSnapshot.cap(key)` of each of its own
keys, the same shared function, so the tick still lands on its line.

**Which snapshot wins.** The watch keeps the newest `generatedAt` it has been sent and ignores one
strictly older; two pushes inside one second are both newest, and the one that arrives later wins.

Example: `fixtures/link-wire.txt`'s `shopping.listWithNote`, one aisle and two lines with notes:

```
6b0d657c                         generatedAt 1_796_040_060
01                               one aisle
0005 6461697279                  "dairy"
000c 446169727920262065676773    "Dairy & eggs"
02                               two lines
  0004 65676773                  key "eggs"
  0004 65676773                  name "eggs"
  0002 3132                      amounts "12"
  02                             not ticked, has a note
  000a 667265652072616e6765      note "free range"
  002a 61646465643a3766…3533     key "added:7f0e3b6c-2d91-4a58-b7e4-0c6a1f9d2e53"
  000c 477265656b20796f67757274  name "Greek yogurt"
  0000                           amounts "" (the row shows nothing under the name)
  03                             ticked, has a note
  000b 7468652062696720747562    note "the big tub"
```

And a tick, framed (`frame.shoppingTick`):

```
SHOPPING_TICK  "garlic" ticked at 1_796_040_125 s
  0006 6761726c6963    key "garlic"
  01                   ticked
  6b0d65bd             1796040125 seconds since the epoch
frame (version 6, FIRST|LAST, seq 0):  06 24 03 00 00 0d 33 17  00 06 67 61 72 6c 69 63 01 6b 0d 65 bd
```

**An older peer.** A version-5 build has never heard of `0x14` or `0x24` and answers each with
`UNKNOWN_TYPE`, leaving the link up. A version-6 build on a link that settled below 6 does the same
(`MessageType.since`) and **sends neither**: `LinkSession.pushShoppingList` and
`LinkSession.sendShoppingTick` return `null`, and `LinkSession.supportsShoppingList` says so. A
version-5 watch simply has no Shopping screen, and a version-6 watch beside a version-5 phone says
"Open LIFT on your phone to load the list." until the phone is updated. Nothing is stripped, because
nothing existing grew. `LinkShoppingTest` (shared) pins it, and `fixtures/link-wire.txt` gained
`frame.helloV6` (a version-6 phone's HELLO, offering 1..6 and still framed at version 1),
`frame.planRequestV6`, `shopping.list`, `shopping.listWithNote`, `shopping.tick` and
`frame.shoppingTick`.

**What the watch keeps.** The newest snapshot, on the watch only, so the list is there when the phone
is not; a tick made with no link is shown at once and sent when the link next settles. Ticks are not
in any backup, on either end. Nothing about the list goes anywhere but the paired phone.

### What v1 carries

- `PLAN_PUSHED` — plan id, revision, name, source (`ROUTINE` / `COACH_PLAN`), optional
  `scheduledFor`, then exercises: name, optional equipment (a lift's identity is name *and*
  equipment), optional note, prescribed sets, and an optional `lastPerformed` so the watch can show
  "last: 185×5 @8".
- `PLAN_REQUEST` — empty. The watch asking the phone to push the current one.
- `SET_LOGGED` — session id, revision, exercise, set index, the set, and when. Optional streaming:
  a phone on the bench stays in step, and nothing is lost if none arrive.
- `SESSION_FINISHED` — the source of truth: session id, revision, day, name, start time, and the
  exercises with their sets (and, from version 4, an optional heart-rate trailer).

## Errors

| Code | Name | Ends the link? |
|---|---|---|
| 1 | `UNSUPPORTED_VERSION` | yes |
| 2 | `MALFORMED_FRAME` | no |
| 3 | `NOT_PAIRED` | no |
| 4 | `UNEXPECTED_MESSAGE` | only during the handshake |
| 5 | `PAYLOAD_TOO_LARGE` | no |
| 6 | `UNKNOWN_TYPE` | no |
| 7 | `PAIRING_REJECTED` | yes |

An error code the receiver does not know is still reported, carrying the peer's own number, rather
than being swallowed.

## What is proven, and what is not

Proven by unit tests, on the JVM, with no device:

- the frame header's byte layout, against the published CRC-16/CCITT-FALSE check value;
- refusal of a newer version, a bad CRC, a truncated frame, a reserved flag;
- fragmentation and reassembly at MTU 23 and 247, sequence wrap, abandoned partials;
- every optional field absent, present, and at its boundaries;
- the handshake, both confirm orders, both rejections, the remembered-peer path, version refusal
  in both directions, and the `NOT_PAIRED` guard in front of a training log;
- `LinkLoopbackTest`: two `LinkSession`s and two `LinkCodec`s talking through an in-memory pipe —
  pairing, a whole plan at a 23-byte MTU, sets and a session coming back, and a corrupted frame
  mid-plan that the link survives;
- `LinkWireFixtureTest`: the committed bytes, which is the only test here that is about more than
  this repo agreeing with itself.

**Not proven, because it needs two radios:** MTU negotiation with a real stack, bonding and the
retry after it, `autoConnect` reconnection, advertising on real Wear hardware (`Wear_Round`-class
AVDs do not emulate a Bluetooth radio, and two emulators cannot bond), and battery cost. Those are
device tests — see `DEVICE-TESTING.md`.

## Changing it

Anything that changes a byte on the wire is a version bump of `LinkProtocol.VERSION`, made in
**both** repos together, with `fixtures/link-wire.txt` regenerated deliberately and reviewed — not
regenerated to make a test pass. A peer at a version the other does not support refuses politely;
that is what the version byte is for, and it only works if the version is actually bumped.
