package com.basic.spendai.reminders

import com.basic.spendai.data.Category
import com.basic.spendai.data.DetectedTransaction
import com.basic.spendai.reminders.CheckIn.Event
import com.basic.spendai.reminders.CheckIn.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class CheckInTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 28)
    private val evening = today.atTime(21, 0).atZone(zone)

    private fun at(daysAgo: Long, hour: Int = 12) = today.minusDays(daysAgo).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun sms(timestamp: Long) =
        DetectedTransaction(smsKey = "$timestamp", sender = "BANK", body = "", amount = 1.0, merchant = null, suggestedCategory = Category.Other, timestamp = timestamp)

    /** Feeds the same event in until something other than a retry comes back; returns the retries. */
    private fun retries(event: Event, now: ZonedDateTime = evening): Pair<Int, Step> {
        var day: CheckIn.Day? = null
        repeat(20) { count ->
            val (updated, step) = CheckIn.next(day, event, now)
            if (step != Step.RETRY) return count to step
            day = updated
        }
        error("never stops")
    }

    @Test
    fun showsOnlyWhenTodayNeedsSomething() {
        assertTrue(CheckIn.shouldShow(loggedToday = 0, spentNothing = false, recentSms = 0))
        assertFalse(CheckIn.shouldShow(loggedToday = 1, spentNothing = false, recentSms = 0))
        assertFalse(CheckIn.shouldShow(loggedToday = 0, spentNothing = true, recentSms = 0))
        assertTrue(CheckIn.shouldShow(loggedToday = 3, spentNothing = false, recentSms = 1))
    }

    @Test
    fun anOldBacklogIsNotRecent() {
        val pending = listOf(sms(at(0)), sms(at(1, hour = 0)), sms(at(2, hour = 23)), sms(at(40)))
        assertEquals(pending.take(2), CheckIn.recentSms(pending, today, zone))
    }

    @Test
    fun everyKindOfRepeatIsLimited() {
        assertEquals(CheckIn.MAX_LATER to Step.STOP, retries(Event.LATER))
        assertEquals(CheckIn.MAX_RETURNS to Step.STOP, retries(Event.LEFT))
        // Never found a good moment: the notification still goes out.
        assertEquals(CheckIn.MAX_WAITS to Step.NOTIFY, retries(Event.BUSY))
    }

    @Test
    fun nothingIsRetriedPastMidnight() {
        val late = today.atTime(23, 50).atZone(zone)
        assertEquals(0 to Step.STOP, retries(Event.LATER, late))
        assertEquals(0 to Step.STOP, retries(Event.LEFT, late))
        assertEquals(0 to Step.NOTIFY, retries(Event.BUSY, late))
    }

    @Test
    fun countsStartAgainTheNextDay() {
        val used = CheckIn.Day(today, later = 2, waits = 4, returns = 1)
        assertEquals(Step.STOP, CheckIn.next(used, Event.LATER, evening).second)
        assertEquals(CheckIn.Day(today.plusDays(1), later = 1) to Step.RETRY, CheckIn.next(used, Event.LATER, evening.plusDays(1)))
    }

    @Test
    fun dayIsSavedAndRead() {
        val day = CheckIn.Day(today, 1, 2, 1)
        assertEquals(day, CheckIn.Day.decode(day.encode()))
        assertNull(CheckIn.Day.decode(null))
        assertNull(CheckIn.Day.decode("rubbish"))
        assertNull(CheckIn.Day.decode("2026-12-28|x|0|0"))
    }

    @Test
    fun yesterdayIsOfferedOnlyWhenItWasMissed() {
        fun offer(expenses: List<Long>, pending: List<Long> = emptyList(), nothing: Boolean = false) =
            CheckIn.offerYesterday(expenses, pending, nothing, today, zone)
        assertTrue(offer(listOf(at(0), at(2))))
        assertFalse("already logged", offer(listOf(at(1), at(2))))
        // Catch-up spends are saved at the start of the day, which must count as that day.
        assertFalse("just caught up", offer(listOf(CheckIn.startOf(today.minusDays(1), zone), at(2))))
        assertFalse("SMS waiting", offer(listOf(at(2)), pending = listOf(at(1))))
        assertFalse("marked empty", offer(listOf(at(2)), nothing = true))
        assertFalse("new user", offer(listOf(at(0))))
    }
}
