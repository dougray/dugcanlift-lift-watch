package com.dugcanlift.liftkit.face

/** What the face knows about today's steps. There is no zero for "cannot know". */
sealed interface StepsState {
    /** Not allowed (never asked, or revoked after being granted): the face says so. */
    data object Unauthorized : StepsState
    /** Allowed, but no reading from today: the face leaves the line out. */
    data object Unavailable : StepsState
    data class Count(val steps: Int) : StepsState

    companion object
}

/** The latest steps value Health Services delivered, with the local day it belongs to. */
data class StepsReading(val dayKey: String, val steps: Int, val atEpochSeconds: Long)

/**
 * The permission is checked first, so a reading left over from before a revocation is never shown;
 * a reading from another day is never today's count.
 */
fun StepsState.Companion.resolve(permissionGranted: Boolean, reading: StepsReading?, today: String): StepsState = when {
    !permissionGranted -> StepsState.Unauthorized
    reading == null || reading.dayKey != today -> StepsState.Unavailable
    else -> StepsState.Count(reading.steps)
}
