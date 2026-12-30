package com.dugcanlift.liftwear

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dugcanlift.liftkit.face.StepsReading
import com.dugcanlift.liftkit.face.StepsState
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.IntervalDataPoint
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
class StepsFeedTest {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val zone = ZoneId.of("America/Chicago")
    private val noon = ZonedDateTime.parse("2026-12-29T12:00:00-06:00").toEpochSecond()
    private val yesterdayNoon = ZonedDateTime.parse("2026-12-28T12:00:00-06:00").toEpochSecond()

    private class Counting : ComplicationRefresher { var n = 0; override fun refresh() { n++ } }

    private class FakeSource(val supported: Boolean = true, val throwOnListen: Boolean = false) : StepsSource {
        var listened = 0
        override suspend fun supportsDailySteps(): Boolean = supported
        override suspend fun listen() { if (throwOnListen) error("Health Services said no"); listened++ }
    }

    @Before fun clear() { ctx.getSharedPreferences("liftwear_face", Context.MODE_PRIVATE).edit().clear().commit() }

    private fun feed(
        granted: Boolean = true, source: StepsSource = FakeSource(), refresh: ComplicationRefresher = NoRefresh,
        store: StepsStore = StepsStore(ctx),
    ) = StepsFeed(store, refresh, source, hasPermission = { granted }, zone = { zone })

    @Test fun `no permission reads Unauthorized even with a stored reading`() {
        val store = StepsStore(ctx)
        store.save(StepsReading("2026-12-29", 5000, noon))
        assertEquals(StepsState.Count(5000), feed(granted = true, store = store).state("2026-12-29"))
        // The permission was granted, then revoked: the number left behind is never shown.
        assertEquals(StepsState.Unauthorized, feed(granted = false, store = store).state("2026-12-29"))
    }

    @Test fun `a reading from yesterday reads Unavailable`() {
        val store = StepsStore(ctx)
        store.save(StepsReading("2026-12-28", 9000, yesterdayNoon))
        assertEquals(StepsState.Unavailable, feed(store = store).state("2026-12-29"))
    }

    @Test fun `a reading from today reads Count`() {
        val f = feed()
        f.onSteps(6240, noon)
        assertEquals(StepsState.Count(6240), f.state("2026-12-29"))
    }

    @Test fun `with nothing stored the state is Unavailable, never a zero count`() {
        assertEquals(StepsState.Unavailable, feed().state("2026-12-29"))
    }

    @Test fun `onSteps refreshes only when the number changed`() {
        val refresh = Counting()
        val f = feed(refresh = refresh)
        f.onSteps(100, noon)
        f.onSteps(100, noon + 60)
        assertEquals(1, refresh.n)
        f.onSteps(130, noon + 120)
        assertEquals(2, refresh.n)
    }

    @Test fun `the same count on a new day is a change`() {
        val refresh = Counting()
        val f = feed(refresh = refresh)
        f.onSteps(0, yesterdayNoon)
        f.onSteps(0, noon)
        assertEquals(2, refresh.n)
    }

    @Test fun `an unsupported device registers nothing and does not crash`() = runBlocking {
        val source = FakeSource(supported = false)
        feed(source = source).register()
        assertEquals(0, source.listened)
        assertEquals(StepsState.Unavailable, feed(source = source).state("2026-12-29"))
    }

    @Test fun `without the permission nothing is registered`() = runBlocking {
        val source = FakeSource()
        feed(granted = false, source = source).register()
        assertEquals(0, source.listened)
    }

    @Test fun `with the permission and support it registers once per call`() = runBlocking {
        val source = FakeSource()
        feed(source = source).register()
        assertEquals(1, source.listened)
    }

    @Test fun `a Health Services failure while registering is swallowed`() = runBlocking {
        feed(source = FakeSource(throwOnListen = true)).register()
    }

    @Test fun `the latest reading survives a new store`() {
        StepsStore(ctx).save(StepsReading("2026-12-29", 4321, noon))
        assertEquals(StepsReading("2026-12-29", 4321, noon), StepsStore(ctx).reading)
    }

    @Test fun `a store with nothing saved has no reading`() {
        assertNull(StepsStore(ctx).reading)
    }

    @Test fun `a batched delivery is stamped with when the steps were counted, not when they arrived`() {
        // The watch booted at 2026-12-28T20:00Z. 9,000 steps ended at 23:55 local (05:55Z the 29th... use an
        // instant on the 28th), and were delivered after midnight.
        val boot = Instant.parse("2026-12-28T20:00:00Z")
        val counted = Duration.between(boot, Instant.parse("2026-12-29T05:55:00Z")) // 23:55 on Dec 28 in Chicago
        val point = IntervalDataPoint(DataType.STEPS_DAILY, 9000L, counted.minusMinutes(5), counted)
        val (steps, at) = latestDailySteps(DataPointContainer(listOf(point)), boot)!!
        assertEquals(9000, steps)
        assertEquals(Instant.parse("2026-12-29T05:55:00Z").epochSecond, at)
        val f = feed()
        f.onSteps(steps, at)
        assertEquals("yesterday's count is not today's", StepsState.Unavailable, f.state("2026-12-29"))
    }

    @Test fun `the latest of several points wins and an empty delivery is nothing`() {
        val boot = Instant.parse("2026-12-29T00:00:00Z")
        fun p(v: Long, endMin: Long) = IntervalDataPoint(DataType.STEPS_DAILY, v, Duration.ofMinutes(endMin - 1), Duration.ofMinutes(endMin))
        assertEquals(300, latestDailySteps(DataPointContainer(listOf(p(100, 10), p(300, 30), p(200, 20))), boot)!!.first)
        assertNull(latestDailySteps(DataPointContainer(emptyList<IntervalDataPoint<Long>>()), boot))
    }
}
