package com.dugcanlift.liftwear

enum class FaceDestination { FOOD_LOG, SESSION, EXERCISES }

/**
 * Where a tap on the complication lands. Decided when the tap arrives, from what is true then, never
 * from what the face said when it was drawn: a "food_log" tap that arrives mid-workout lands on the
 * workout, and a "workout" tap from a face that has not redrawn since the set ended goes Home.
 * A routed launch never pops a running session.
 */
object FaceRouting {
    const val EXTRA = "lift.face.destination"
    const val FOOD_LOG = "food_log"
    const val WORKOUT = "workout"

    /** `null` means no routing: open as the app always opens (Home). */
    fun resolve(requested: String?, sessionRunning: Boolean, guided: Boolean): FaceDestination? = when (requested) {
        FOOD_LOG -> when {
            guided && sessionRunning -> FaceDestination.SESSION
            sessionRunning -> FaceDestination.EXERCISES
            else -> FaceDestination.FOOD_LOG
        }
        WORKOUT -> when {
            !sessionRunning -> null
            guided -> FaceDestination.SESSION
            else -> FaceDestination.EXERCISES
        }
        else -> null
    }
}
