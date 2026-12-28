package com.basic.spendai.reminders

import com.basic.spendai.data.DetectedTransaction
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * The full-screen check-in's decisions, in plain code: whether today needs one, and what happens
 * when it can't be shown, is put off, or is left without an answer.
 */
object CheckIn {
    const val MAX_LATER = 2
    const val MAX_WAITS = 4
    const val MAX_RETURNS = 1
    const val RETRY_MINUTES = 15L

    /** SMS spends shown on the screen; the rest are one tap away in the app. */
    const val MAX_SMS = 5

    /** What has already happened on [date], so the screen can't keep coming back. */
    data class Day(val date: LocalDate, val later: Int = 0, val waits: Int = 0, val returns: Int = 0) {
        fun encode() = "$date|$later|$waits|$returns"

        companion object {
            /** Null for anything unreadable. */
            fun decode(text: String?): Day? = runCatching {
                val (date, later, waits, returns) = text!!.split('|')
                Day(LocalDate.parse(date), later.toInt(), waits.toInt(), returns.toInt())
            }.getOrNull()
        }
    }

    enum class Event {
        /** It's time, but the user is on a call, watching a video… */
        BUSY,
        /** The user tapped "Later". */
        LATER,
        /** The user went Home or to another app without answering. */
        LEFT,
    }

    enum class Step { RETRY, NOTIFY, STOP }

    /** What to do after [event], and the day's updated counts. Nothing is ever retried past midnight. */
    fun next(saved: Day?, event: Event, now: ZonedDateTime): Pair<Day, Step> {
        val day = today(saved, now.toLocalDate())
        val fits = retryIsToday(now)
        return when (event) {
            Event.BUSY -> if (fits && day.waits < MAX_WAITS) day.copy(waits = day.waits + 1) to Step.RETRY else day to Step.NOTIFY
            Event.LATER -> if (fits && day.later < MAX_LATER) day.copy(later = day.later + 1) to Step.RETRY else day to Step.STOP
            Event.LEFT -> if (fits && day.returns < MAX_RETURNS) day.copy(returns = day.returns + 1) to Step.RETRY else day to Step.STOP
        }
    }

    /** [saved] if it's about [date], else a fresh day. */
    fun today(saved: Day?, date: LocalDate): Day = saved?.takeIf { it.date == date } ?: Day(date)

    fun retryIsToday(now: ZonedDateTime): Boolean = now.plusMinutes(RETRY_MINUTES).toLocalDate() == now.toLocalDate()

    /** Pending SMS spends from today or yesterday. Older ones are a backlog, not today's check-in. */
    fun recentSms(pending: List<DetectedTransaction>, today: LocalDate, zone: ZoneId): List<DetectedTransaction> {
        val since = startOf(today.minusDays(1), zone)
        return pending.filter { it.timestamp >= since }
    }

    fun shouldShow(loggedToday: Int, spentNothing: Boolean, recentSms: Int): Boolean =
        recentSms > 0 || (loggedToday == 0 && !spentNothing)

    /**
     * Whether to ask about yesterday too: it has no spends (saved or waiting), wasn't marked empty,
     * and the user was already tracking before it.
     */
    fun offerYesterday(expenses: List<Long>, pending: List<Long>, spentNothing: Boolean, today: LocalDate, zone: ZoneId): Boolean {
        val from = startOf(today.minusDays(1), zone)
        val until = startOf(today, zone)
        return !spentNothing && expenses.any { it < from } && (expenses + pending).none { it in from until until }
    }

    fun startOf(date: LocalDate, zone: ZoneId): Long = date.atStartOfDay(zone).toInstant().toEpochMilli()

    fun retryAt(now: Instant): Instant = now.plus(Duration.ofMinutes(RETRY_MINUTES))
}
