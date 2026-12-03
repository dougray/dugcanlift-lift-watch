package com.dugcanlift.liftkit

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * How effort is shown on the watch: RPE as logged, or RIR (reps in reserve), 10 - RPE. **Storage,
 * LIFT Link and everything the phone receives stay RPE**; this is the display and nothing else, the
 * same arrangement [WeightUnit] has with kilograms.
 */
enum class EffortScale(val id: String) {
    RPE("rpe"), RIR("rir");

    companion object {
        fun fromId(id: String?): EffortScale? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Effort text under either scale: a port of dugcanlift-kit-android's `Effort` (and the iOS kit's,
 * and `data/effort-reference.mjs`), checked against the kit's `effort-cases.json`. Spec: LIFT
 * superproject `docs/superpowers/specs/2026-12-02-train-from-alpha-progression-design.md`, rule 4.
 *
 * A port rather than the kit itself because this repo resolves nothing from JitPack: `:liftkit` is
 * plain Kotlin with one dependency, and the rule is fifty lines the fixture holds to the kit's answers.
 *
 * RIR is 10 - RPE, rounded to two decimals and trimmed, so 7.3 reads "2.7", never
 * "2.7000000000000002". An RPE outside 0...10 keeps its RPE text and label under either scale, so
 * nothing is hidden or invented.
 */
object Effort {

    /** "RPE" or "RIR": a field's label. */
    fun label(scale: EffortScale): String = if (scale == EffortScale.RIR) "RIR" else "RPE"

    /** The number alone: 8.5 reads "1.5" under RIR. */
    fun text(rpe: Double, scale: EffortScale): String =
        if (shownAsRir(rpe, scale)) number(10 - rpe) else number(rpe)

    /** Beside a set: "@8", or "RIR 2" (an "@2" would read as RPE). */
    fun inline(rpe: Double, scale: EffortScale): String =
        if (shownAsRir(rpe, scale)) "RIR ${text(rpe, scale)}" else "@${number(rpe)}"

    /** With its label: "RPE 8" or "RIR 2". */
    fun labeled(rpe: Double, scale: EffortScale): String =
        if (shownAsRir(rpe, scale)) "RIR ${text(rpe, scale)}" else "RPE ${number(rpe)}"

    /** The RPE to store for a typed value: RIR 2 stores RPE 8. Outside 0...10 is refused (null). */
    fun rpe(typed: Double, scale: EffortScale): Double? {
        if (!inRange(typed)) return null
        return if (scale == EffortScale.RIR) number(10 - typed).toDouble() else typed
    }

    private fun inRange(v: Double) = v.isFinite() && v >= 0 && v <= 10

    private fun shownAsRir(rpe: Double, scale: EffortScale) = scale == EffortScale.RIR && inRange(rpe)

    /**
     * At most two decimals, trailing zeros dropped: the kit's `TrainText.number`. Half away from zero
     * on the value's shortest decimal string (`BigDecimal.valueOf`), which is the kit's `DecimalText`
     * and `roundText` in its `dough-reference.mjs`, so a binary tie rounds as it does in every build.
     * Locale-free, unlike a `"%.1f".format`.
     */
    internal fun number(value: Double): String {
        if (!value.isFinite()) return value.toString()
        val scaled = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
        // A negative that rounds to zero must not print "-0", and stripTrailingZeros has left "0.00"
        // as it was on some runtimes.
        if (scaled.signum() == 0) return "0"
        return scaled.stripTrailingZeros().toPlainString()
    }
}

/**
 * The Log set screen's effort stepper, in half points, over RPE 6...10 — the range LIFT for Apple
 * Watch's stepper has always covered. Under RIR it reads 4...0 and still logs RPE 6...10, because
 * the value it holds is the RPE the phone will store.
 *
 * **Plus raises the number on screen in either scale**, so under RIR plus is one rep more in reserve,
 * which is half a point less RPE. The dash ("no effort recorded") sits past the smallest number shown:
 * minus from RPE 6 or from RIR 0 clears it, and plus from a dash shows that smallest number again.
 * Under RPE this is exactly the stepper the watch had before RIR.
 */
object EffortStepper {
    const val LOWEST_RPE = 6.0
    const val HIGHEST_RPE = 10.0
    const val STEP = 0.5

    fun up(rpe: Double?, scale: EffortScale): Double? = when (scale) {
        EffortScale.RPE -> ((rpe ?: (LOWEST_RPE - STEP)) + STEP).coerceAtMost(HIGHEST_RPE)
        EffortScale.RIR -> if (rpe == null) HIGHEST_RPE else (rpe - STEP).coerceAtLeast(LOWEST_RPE)
    }

    fun down(rpe: Double?, scale: EffortScale): Double? = when (scale) {
        EffortScale.RPE -> rpe?.let { (it - STEP).takeIf { v -> v >= LOWEST_RPE } }
        EffortScale.RIR -> rpe?.let { (it + STEP).takeIf { v -> v <= HIGHEST_RPE } }
    }
}
