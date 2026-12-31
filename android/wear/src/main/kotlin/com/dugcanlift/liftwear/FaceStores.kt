package com.dugcanlift.liftwear

import android.content.Context
import android.util.Base64
import com.dugcanlift.liftkit.face.GoalsState
import com.dugcanlift.liftkit.face.LedgerStorage
import com.dugcanlift.liftkit.face.FaceGoals
import com.dugcanlift.liftkit.face.StepsReading

/** The face's own preferences file, apart from the food log's: nothing the log does can reach it. */
private const val FACE_PREFS = "liftwear_face"

/** SharedPreferences bytes for the day ledger. The first quarantined blob wins, as with [PrefsLogStorage]. */
class PrefsLedgerStorage(context: Context) : LedgerStorage {
    private val prefs = context.applicationContext.getSharedPreferences(FACE_PREFS, Context.MODE_PRIVATE)
    /**
     * A stored value that is not valid base64 (a damaged preferences file) comes back as its own raw
     * bytes: they are not a ledger, so [DayLedger] reads no day from them and parks them on the next
     * record, instead of a complication request dying on the exception.
     */
    override fun read(): ByteArray? = prefs.getString(KEY, null)?.let {
        try { Base64.decode(it, Base64.NO_WRAP) } catch (e: IllegalArgumentException) { it.toByteArray() }
    }
    override fun write(bytes: ByteArray) { prefs.edit().putString(KEY, Base64.encodeToString(bytes, Base64.NO_WRAP)).commit() }
    override fun quarantine(bytes: ByteArray) {
        if (prefs.contains(CORRUPT_KEY)) return
        prefs.edit().putString(CORRUPT_KEY, Base64.encodeToString(bytes, Base64.NO_WRAP)).commit()
    }

    private companion object {
        const val KEY = "day_ledger"
        const val CORRUPT_KEY = "day_ledger.corrupt"
    }
}

/**
 * The lifter's goals on this watch, as plain preference keys (the wear module carries no JSON
 * library, and six numbers do not need one). Until the Goals screen is saved once the state is
 * unconfirmed, whatever the defaults are.
 */
class GoalsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FACE_PREFS, Context.MODE_PRIVATE)

    var state: GoalsState
        get() {
            val d = FaceGoals.DEFAULT
            return GoalsState(
                goals = FaceGoals(
                    kcal = prefs.getInt(KCAL, d.kcal), proteinG = prefs.getInt(PROTEIN, d.proteinG),
                    carbsG = prefs.getInt(CARBS, d.carbsG), fatG = prefs.getInt(FAT, d.fatG), steps = prefs.getInt(STEPS, d.steps),
                ),
                confirmed = prefs.getBoolean(CONFIRMED, false),
            )
        }
        set(value) {
            prefs.edit()
                .putInt(KCAL, value.goals.kcal).putInt(PROTEIN, value.goals.proteinG).putInt(CARBS, value.goals.carbsG)
                .putInt(FAT, value.goals.fatG).putInt(STEPS, value.goals.steps).putBoolean(CONFIRMED, value.confirmed)
                .commit()
        }

    private companion object {
        const val KCAL = "goal_kcal"; const val PROTEIN = "goal_protein"; const val CARBS = "goal_carbs"
        const val FAT = "goal_fat"; const val STEPS = "goal_steps"; const val CONFIRMED = "goals_confirmed"
    }
}

/**
 * The latest daily step count Health Services delivered, and the local day it was for: one reading,
 * overwritten, because the face only ever shows today's number. Kept on the watch, in the face's own
 * preferences file, and never sent anywhere.
 */
class StepsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FACE_PREFS, Context.MODE_PRIVATE)

    val reading: StepsReading?
        get() {
            val day = prefs.getString(DAY, null) ?: return null
            if (!prefs.contains(COUNT)) return null
            return StepsReading(day, prefs.getInt(COUNT, 0), prefs.getLong(AT, 0L))
        }

    /** How many times the lifter has refused the steps permission; Android asks at most twice. */
    var refusals: Int
        get() = prefs.getInt(REFUSALS, 0)
        set(value) { prefs.edit().putInt(REFUSALS, value).commit() }

    fun save(reading: StepsReading) {
        prefs.edit().putString(DAY, reading.dayKey).putInt(COUNT, reading.steps).putLong(AT, reading.atEpochSeconds).commit()
    }

    private companion object {
        const val DAY = "steps_day"; const val COUNT = "steps_count"; const val AT = "steps_at"
        const val REFUSALS = "steps_refusals"
    }
}
