package ua.svitlo.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

val KYIV: ZoneId = ZoneId.of("Europe/Kyiv")

/** Outage interval within one day, minutes from 00:00; end may be 1440. */
data class Interval(val start: Int, val end: Int) {
    init {
        require(start in 0..1440 && end in 0..1440 && start < end) { "bad interval $start-$end" }
    }

    override fun toString(): String = "${hhmm(start)}–${hhmm(end)}"

    companion object {
        fun hhmm(m: Int): String = "%02d:%02d".format(m / 60, m % 60)
    }
}

/** What a single post says about one date for the selected queue. */
sealed class PostFact {
    abstract val date: LocalDate

    data class Schedule(override val date: LocalDate, val outages: List<Interval>) : PostFact()
    data class NoOutages(override val date: LocalDate) : PostFact()
    data class Emergency(override val date: LocalDate) : PostFact()
    data class EmergencyOver(override val date: LocalDate) : PostFact()
}

/** A text item from a source (Telegram post or web article). */
data class SourcePost(
    val id: String,
    val text: String,
    val publishedAt: Instant,
)

/** Resulting state for one date after all posts were applied in time order. */
data class DaySchedule(
    val date: LocalDate,
    val outages: List<Interval>,
    val hasSchedule: Boolean,
    val emergency: Boolean,
    val sourceId: String,
    val publishedAt: Instant,
)
