package com.dugcanlift.liftwear

import android.app.PendingIntent
import androidx.wear.watchface.complications.data.*
import com.dugcanlift.liftkit.face.FaceLines
import com.dugcanlift.liftkit.face.FaceWords
import java.time.Instant
import java.time.ZoneId

/** What each complication type says about [FaceLines]. Pure over its inputs, so it is checked without a watch. */
object FaceComplicationContent {
    fun build(type: ComplicationType, lines: FaceLines, tap: PendingIntent?, words: FaceWords, nowMillis: Long): ComplicationData {
        val description = plain(describe(lines))
        return when (type) {
            ComplicationType.LONG_TEXT -> {
                val countdown = restCountdown(lines, words, nowMillis)
                val title: String? = if (countdown != null || lines.detail != null || lines.source != null) lines.headline else null
                val text: ComplicationText = countdown ?: plain(lines.detail ?: lines.source ?: lines.headline)
                LongTextComplicationData.Builder(text, description)
                    .also { b -> title?.let { b.setTitle(plain(it)) } }
                    .setTapAction(tap)
                    .build()
            }
            ComplicationType.SHORT_TEXT ->
                ShortTextComplicationData.Builder(plain(lines.shortText), description)
                    .also { b -> lines.shortTitle?.let { b.setTitle(plain(it)) } }
                    .setTapAction(tap)
                    .build()
            ComplicationType.RANGED_VALUE -> {
                val progress = lines.progress
                // No goal means no arc: a zero arc would claim the lifter has eaten nothing against a goal.
                if (progress == null || progress.max <= 0f) NoDataComplicationData()
                else RangedValueComplicationData.Builder(progress.value.coerceIn(0f, progress.max), 0f, progress.max, description)
                    .setText(plain(lines.progressText ?: lines.shortText))
                    .also { b -> (lines.progressTitle ?: lines.shortTitle)?.let { b.setTitle(plain(it)) } }
                    .setTapAction(tap)
                    .build()
            }
            else -> NoDataComplicationData()
        }
    }

    /**
     * "185 x 8  rest 01:12" with the clock drawn by the face itself from the rest's end time, so one
     * data push covers the whole rest and nothing redraws each second.
     */
    private fun restCountdown(lines: FaceLines, words: FaceWords, nowMillis: Long): ComplicationText? {
        val end = lines.restEndsAtEpochMillis ?: return null
        if (end <= nowMillis) return null
        val template = words.prescriptionWithRest(lines.prescription, "^1") ?: return null
        return TimeDifferenceComplicationText.Builder(TimeDifferenceStyle.STOPWATCH, CountDownTimeReference(Instant.ofEpochMilli(end)))
            .setText(template)
            .build()
    }

    private fun describe(lines: FaceLines): String =
        listOfNotNull(lines.headline, lines.detail, lines.steps, lines.source).joinToString(", ")

    private fun plain(text: String): ComplicationText = PlainComplicationText.Builder(text).build()
}

/** The start of the next local day: `LocalDate.plusDays(1).atStartOfDay(zone)`, never "now + 24 h" (a day is 23 or 25 hours twice a year). */
fun midnightAfter(nowMillis: Long, zone: ZoneId): Long =
    Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
