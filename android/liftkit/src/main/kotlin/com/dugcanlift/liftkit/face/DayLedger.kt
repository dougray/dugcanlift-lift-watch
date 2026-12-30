package com.dugcanlift.liftkit.face

import com.dugcanlift.liftkit.LoggedFood
import com.dugcanlift.liftkit.dayKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.ZoneId

/** One logged food as the face needs it: its local day and its macros, already scaled to the grams eaten. */
@Serializable
data class LedgerEntry(
    val dayKey: String,
    val loggedAtEpochSeconds: Long,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
)

/** A day's sums. Unrounded: the face rounds the sum once, never each entry. */
data class DayTotals(val kcal: Double, val proteinG: Double, val carbsG: Double, val fatG: Double, val entryCount: Int) {
    companion object { val EMPTY = DayTotals(0.0, 0.0, 0.0, 0.0, 0) }
}

interface LedgerStorage {
    fun read(): ByteArray?
    fun write(bytes: ByteArray)
    /** Bytes this build could not decode, set aside before anything overwrites them. The first one wins. */
    fun quarantine(bytes: ByteArray)
}

class InMemoryLedgerStorage : LedgerStorage {
    private var bytes: ByteArray? = null
    var quarantined: ByteArray? = null; private set
    override fun read(): ByteArray? = bytes
    override fun write(bytes: ByteArray) { this.bytes = bytes }
    override fun quarantine(bytes: ByteArray) { if (quarantined == null) quarantined = bytes }
}

@Serializable private data class StoredLedger(val entries: List<LedgerEntry> = emptyList())

/**
 * Seven local days of what this watch logged, kept apart from [com.dugcanlift.liftkit.StandaloneFoodLog]
 * on purpose: the food log is what a watch with no phone exports, and export, clear and remove must
 * never change what the face shows. Nothing there touches this store, and this store shares no
 * storage with it.
 *
 * Pruning is relative to the day of the entry being recorded, never to a second clock: a watch that
 * restamps to 2016 after a flat battery records a 2016 food without erasing the newer days. A read
 * never writes.
 */
class DayLedger(private val storage: LedgerStorage, private val zone: () -> ZoneId = { ZoneId.systemDefault() }) {
    val retainedDays: Int = 7

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** What storage holds, or null for bytes that are not a ledger at all. */
    private fun load(): List<LedgerEntry>? {
        val bytes = storage.read() ?: return emptyList()
        return runCatching { json.decodeFromString(StoredLedger.serializer(), String(bytes)).entries }.getOrNull()
    }

    fun record(food: LoggedFood) {
        val existing: List<LedgerEntry> = load() ?: run { storage.read()?.let { storage.quarantine(it) }; emptyList() }
        val scale = food.grams / 100.0
        val entry = LedgerEntry(
            dayKey = dayKey(food.loggedAtEpochSeconds, zone()),
            loggedAtEpochSeconds = food.loggedAtEpochSeconds,
            kcal = food.food.kcal * scale,
            proteinG = food.food.protein * scale,
            carbsG = food.food.carbs * scale,
            fatG = food.food.fat * scale,
        )
        val oldest = LocalDate.parse(entry.dayKey).minusDays((retainedDays - 1).toLong()).toString()
        val kept = (existing + entry).filter { it.dayKey >= oldest }.sortedBy { it.loggedAtEpochSeconds }
        storage.write(json.encodeToString(StoredLedger.serializer(), StoredLedger(kept)).toByteArray())
    }

    fun totals(dayKey: String): DayTotals {
        val day = (load() ?: emptyList()).filter { it.dayKey == dayKey }
        if (day.isEmpty()) return DayTotals.EMPTY
        return DayTotals(day.sumOf { it.kcal }, day.sumOf { it.proteinG }, day.sumOf { it.carbsG }, day.sumOf { it.fatG }, day.size)
    }
}
