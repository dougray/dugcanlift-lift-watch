package com.dugcanlift.liftwear

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.health.services.client.HealthServices
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.setPassiveListenerService
import com.dugcanlift.liftkit.dayKey
import com.dugcanlift.liftkit.face.StepsReading
import com.dugcanlift.liftkit.face.StepsState
import com.dugcanlift.liftkit.face.resolve
import kotlinx.coroutines.CancellationException
import android.os.SystemClock
import java.time.Instant
import java.time.ZoneId

/** Where daily steps come from: the platform's Health Services, or a test's fake. */
interface StepsSource {
    /** Whether this watch's Health Services can report [DataType.STEPS_DAILY] passively. */
    suspend fun supportsDailySteps(): Boolean

    /**
     * Asks the platform to deliver daily steps to [StepsListenerService]. The registration does not
     * survive a reboot (Health Services drops passive registrations), so it is made again every time
     * the app opens; until then a restarted watch shows the last count or falls back to calories.
     */
    suspend fun listen()
}

/**
 * Passive monitoring: Health Services calls [StepsListenerService] when the day's count changes, with
 * no foreground service and nothing held open by this app. Like [HeartRateRecorder] it uses the
 * library's own `suspend` extensions, so Guava stays off the compile classpath.
 */
class HealthServicesStepsSource(context: Context) : StepsSource {
    private val client = HealthServices.getClient(context.applicationContext).passiveMonitoringClient

    override suspend fun supportsDailySteps(): Boolean =
        DataType.STEPS_DAILY in client.getCapabilities().supportedDataTypesPassiveMonitoring

    override suspend fun listen() {
        val config = PassiveListenerConfig.builder().setDataTypes(setOf(DataType.STEPS_DAILY)).build()
        client.setPassiveListenerService(StepsListenerService::class.java, config)
    }
}

/**
 * Today's steps for the face. The permission is read at the time of asking, so a revocation takes
 * effect on the very next draw, and a number left behind from before it is never shown
 * ([StepsState.resolve] checks the permission first).
 *
 * **Nothing here is load-bearing.** A watch whose Health Services cannot report daily steps, a refused
 * permission, a platform error while registering: each costs the face its steps line (it reads
 * "allow in LIFT" or leaves the line out) and nothing else.
 */
class StepsFeed(
    private val store: StepsStore,
    private val refresh: ComplicationRefresher,
    private val source: StepsSource,
    private val hasPermission: () -> Boolean,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    constructor(context: Context, store: StepsStore = StepsStore(context), refresh: ComplicationRefresher = SystemComplicationRefresher(context)) :
        this(store, refresh, HealthServicesStepsSource(context),
            hasPermission = { context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED })

    val permitted: Boolean get() = hasPermission()

    fun state(today: String): StepsState = StepsState.resolve(hasPermission(), store.reading, today)

    /** Registers for daily steps when the permission is held and the watch can report them; otherwise registers nothing. */
    suspend fun register() {
        if (!hasPermission()) return
        try {
            if (source.supportsDailySteps()) source.listen()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Health Services unavailable, too old, or refusing: the face simply has no steps.
        }
    }

    /** A new daily total arrived. Stored under the local day it arrived on; the face is told only if it differs. */
    fun onSteps(steps: Int, atEpochSeconds: Long) {
        val reading = StepsReading(dayKey(atEpochSeconds, zone()), steps, atEpochSeconds)
        val before = store.reading
        if (before != null && before.dayKey == reading.dayKey && before.steps == reading.steps) return
        store.save(reading)
        refresh.refresh()
    }

    /** The permission was taken away: the face must stop showing a number. */
    fun permissionLost() = refresh.refresh()
}

/**
 * The newest daily total in a delivery and the moment it was **counted**. Health Services batches
 * background delivery, so 9,000 steps counted at 23:55 can arrive at 00:03; stamping it with the
 * arrival time would file yesterday's count under today. Each point's own end time (a duration from
 * boot, turned into an instant by [bootInstant]) is what the day is decided on.
 */
internal fun latestDailySteps(dataPoints: DataPointContainer, bootInstant: Instant): Pair<Int, Long>? {
    val latest = dataPoints.getData(DataType.STEPS_DAILY).maxByOrNull { it.endDurationFromBoot } ?: return null
    val steps = latest.value.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    return steps to latest.getEndInstant(bootInstant).epochSecond
}

/** Health Services' delivery point for [DataType.STEPS_DAILY]. Bound only by the system's own permission. */
class StepsListenerService : PassiveListenerService() {
    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
        val bootInstant = Instant.now().minusMillis(SystemClock.elapsedRealtime())
        val (steps, countedAt) = latestDailySteps(dataPoints, bootInstant) ?: return
        StepsFeed(this).onSteps(steps, countedAt)
    }

    override fun onPermissionLost() = StepsFeed(this).permissionLost()
}
