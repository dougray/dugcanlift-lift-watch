package com.dugcanlift.liftkit.link

/**
 * SHARED SOURCE — identical in `dugcanlift-lift-watch` and `dugcanlift-lift`, along with
 * `fixtures/link-wire.txt`. See [LinkProtocol]'s file comment.
 *
 * These are the objects `LinkWireFixtureTest` encodes and compares against the committed bytes.
 * They are deliberately awkward: a set that prescribes only reps, a set that prescribes nothing,
 * an exercise with no equipment, a left and a right set. A fixture made of round, complete data
 * would pass while every optional field was being written as a zero.
 */
object LinkFixtures {
    const val PLAN_ID = "9b1d7f5a-3c42-4e18-9a60-7d2c5e8f1b03"
    const val SESSION_ID = "1f4c8a26-70d5-4b93-8e11-6a0b3d9c2457"

    /** 185 lb to the gram. A number that is round in pounds and not in kilograms, on purpose. */
    const val BENCH_KG = 83.915

    /** Version 5: 142 bpm at 1_762_800_000 s. */
    val runHeartRate = RunHeartRate(bpm = 142, atEpochSec = 1_762_800_000L)

    /**
     * Version 6: a shopping list with a derived line, a non-ASCII one (the n-tilde is two UTF-8
     * bytes, and the length prefix counts bytes, not characters), a line added by hand with no
     * amounts (an empty string, `0000`, never absent), and a ticked line in a second aisle.
     */
    const val ADDED_LEMONS = "added:4c1d9e2a-8b3f-4f6e-a1d0-5e7b9c2f3a81"
    const val ADDED_YOGURT = "added:7f0e3b6c-2d91-4a58-b7e4-0c6a1f9d2e53"

    val shoppingList = ShoppingSnapshot(
        generatedAtEpochSec = 1_796_040_000L,
        sections = listOf(
            ShoppingSnapshot.Section(
                "produce", "Produce",
                listOf(
                    ShoppingSnapshot.Line("garlic", "garlic", "3 cloves", ticked = false),
                    ShoppingSnapshot.Line("jalape\u00f1o", "jalape\u00f1o", "2", ticked = true),
                    ShoppingSnapshot.Line(ADDED_LEMONS, "Lemons", "", ticked = false),
                ),
            ),
            ShoppingSnapshot.Section(
                "canned", "Canned & jarred",
                listOf(ShoppingSnapshot.Line("coconut milk", "coconut milk", "1 can", ticked = true)),
            ),
        ),
    )

    /** Version 6: notes, one on an unticked line (flags `02`) and one on a ticked one (`03`). */
    val shoppingListWithNote = ShoppingSnapshot(
        generatedAtEpochSec = 1_796_040_060L,
        sections = listOf(
            ShoppingSnapshot.Section(
                "dairy", "Dairy & eggs",
                listOf(
                    ShoppingSnapshot.Line("eggs", "eggs", "12", ticked = false, note = "free range"),
                    ShoppingSnapshot.Line(ADDED_YOGURT, "Greek yogurt", "", ticked = true, note = "the big tub"),
                ),
            ),
        ),
    )

    /** Version 6: garlic ticked on the watch at 1_796_040_125 s. */
    val shoppingTick = ShoppingTick("garlic", ticked = true, atEpochSec = 1_796_040_125L)

    /** What a version-6 phone opens with: it offers 1..6. Framed at version 1, as every HELLO is. */
    val helloV6 = Hello(1, 6, null, "Pixel 8", byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))

    val nonce: ByteArray = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
    val peerNonce: ByteArray = byteArrayOf(-1, -2, -3, -4, -5, -6, -7, -8)

    val hello = Hello(1, 1, null, "Pixel 8", nonce)
    val helloAck = Hello(1, 1, 1, "Galaxy Watch6", peerNonce)

    val plan = Plan(
        planId = PLAN_ID,
        revision = 3,
        name = "Upper A",
        source = PlanSource.ROUTINE,
        scheduledFor = "2026-09-21",
        exercises = listOf(
            PlanExercise(
                name = "Bench Press",
                equipment = "Barbell",
                sets = listOf(
                    PrescribedSet(weightKg = BENCH_KG, reps = 5, rpe = 8.0, restSeconds = 180),
                    PrescribedSet(reps = 5),                       // "five reps, you pick the weight"
                    PrescribedSet(),                               // prescribes nothing at all
                ),
                lastPerformed = LastPerformed(BENCH_KG, 5, 8.0, "2026-09-14"),
            ),
            PlanExercise(
                name = "Lat Pulldown",
                equipment = "Cable",
                note = "slow eccentric",
                sets = listOf(PrescribedSet(weightKg = 60.0, reps = 10)),
            ),
        ),
    )

    /**
     * The version-2 addition, and deliberately awkward in the same way [plan] is: an each-side
     * exercise (three... no, two prescribed rows, so four sets to perform), one of them a named
     * left, a blank weight throughout, no equipment, no note, no `lastPerformed`, and no
     * `scheduledFor`. Every version-2 byte is in here and nothing else is.
     *
     * `PrescribedSet(reps = 8)` is PLAN-FORMAT's `[null, 8]`: eight reps, you pick the weight. It is
     * here rather than a weighted set because a sided plan is exactly where a zero would be most
     * tempting to write.
     */
    val sidedPlan = Plan(
        planId = PLAN_ID,
        revision = 4,
        name = "Legs",
        source = PlanSource.COACH_PLAN,
        scheduledFor = null,
        exercises = listOf(
            PlanExercise(
                name = "Split Squat",
                sets = listOf(
                    PrescribedSet(reps = 8),
                    PrescribedSet(reps = 8, side = LogSide.LEFT),   // one extra, left only
                ),
                eachSide = true,
            ),
        ),
    )

    /**
     * The version-3 addition, awkward in the same way: a superset of two (PLAN-FORMAT "Set types"'s
     * own example), a drop set with no weight, a drop set that also names a side -- the kind and the
     * side sharing a set, which is exactly where a reader comparing rather than masking would go
     * wrong -- and a rest-pause set. Every first set is straight, as it must be. Every version-3
     * byte is in here and nothing else new is.
     */
    val setTypesPlan = Plan(
        planId = PLAN_ID,
        revision = 5,
        name = "Upper B",
        source = PlanSource.COACH_PLAN,
        scheduledFor = null,
        exercises = listOf(
            PlanExercise(
                name = "Dumbbell Bench Press",
                equipment = "Dumbbell",
                sets = listOf(PrescribedSet(reps = 10), PrescribedSet(reps = 10)),
                group = 1,
            ),
            PlanExercise(
                name = "Seated Cable Row",
                equipment = "Cable",
                sets = listOf(PrescribedSet(reps = 12)),
                group = 1,
            ),
            PlanExercise(
                name = "Triceps Pushdown",
                equipment = "Cable",
                sets = listOf(
                    PrescribedSet(weightKg = 30.0, reps = 12),
                    PrescribedSet(reps = 10, kind = SetKind.DROP),                       // blank weight
                    PrescribedSet(reps = 10, side = LogSide.LEFT, kind = SetKind.DROP),  // side and kind
                ),
            ),
            PlanExercise(
                name = "Barbell Curl",
                sets = listOf(PrescribedSet(reps = 8), PrescribedSet(reps = 4, kind = SetKind.REST_PAUSE)),
            ),
        ),
    )

    val session = FinishedSession(
        sessionId = SESSION_ID,
        revision = 1,
        day = "2026-09-21",
        name = "Upper A",
        startedAtEpochSeconds = 1758441600L,
        exercises = listOf(
            FinishedExercise(
                name = "Bench Press",
                equipment = "Barbell",
                sets = listOf(
                    LoggedSet(weightKg = BENCH_KG, reps = 5, rpe = 8.0),
                    LoggedSet(reps = 5),
                ),
            ),
            FinishedExercise(
                name = "Split Squat",
                sets = listOf(
                    LoggedSet(weightKg = 40.0, reps = 8, side = LogSide.LEFT),
                    LoggedSet(weightKg = 40.0, reps = 8, side = LogSide.RIGHT),
                ),
            ),
        ),
    )

    /**
     * The version-4 addition, awkward in the same way: [session] again with a heart rate on three of
     * its four sets -- one bench set measured and one not, and both sides of the split squat, so the
     * bpm byte rides beside the side byte under one mask -- and the session's average and maximum.
     * Every version-4 byte is in here and nothing else new is.
     */
    val heartRateSession = session.copy(
        revision = 2,
        exercises = listOf(
            FinishedExercise(
                name = "Bench Press",
                equipment = "Barbell",
                sets = listOf(
                    LoggedSet(weightKg = BENCH_KG, reps = 5, rpe = 8.0, maxBpm = 142),
                    LoggedSet(reps = 5),                                   // nothing measured
                ),
            ),
            FinishedExercise(
                name = "Split Squat",
                sets = listOf(
                    LoggedSet(weightKg = 40.0, reps = 8, side = LogSide.LEFT, maxBpm = 131),
                    LoggedSet(weightKg = 40.0, reps = 8, side = LogSide.RIGHT, maxBpm = 129),
                ),
            ),
        ),
        averageBpm = 118,
        maxBpm = 156,
    )

    val report = LoggedSetReport(
        sessionId = SESSION_ID,
        revision = 1,
        exerciseName = "Bench Press",
        equipment = "Barbell",
        setIndex = 2,
        set = LoggedSet(weightKg = BENCH_KG, reps = 5, rpe = 8.0),
        loggedAtEpochSeconds = 1758445200L,
    )

    val ack = LinkAck(MessageType.SESSION_FINISHED, SESSION_ID, 1, AckOutcome.ACCEPTED)

    val error = LinkErrorMessage(LinkError.UNSUPPORTED_VERSION, "peer speaks 2..2")

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun unhex(text: String): ByteArray {
        val clean = text.trim()
        require(clean.length % 2 == 0) { "odd-length hex" }
        return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
