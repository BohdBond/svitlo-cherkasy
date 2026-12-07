package ua.svitlo.core

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

enum class PowerState { ON, OFF, EMERGENCY, UNKNOWN }

data class Status(
    val state: PowerState,
    /** When the current state ends; null if not known within the published schedules. */
    val until: LocalDateTime?,
    val minutesLeft: Long?,
    /** For OFF: when power returns. For ON: when the next outage ends (for "далі без світла до"). */
    val nextChangeAfter: LocalDateTime?,
)

data class AbsInterval(val start: LocalDateTime, val end: LocalDateTime)

object StatusCalc {

    fun outagesAbsolute(days: Map<LocalDate, DaySchedule>, from: LocalDate): List<AbsInterval> {
        val list = mutableListOf<AbsInterval>()
        var d = from
        while (days[d]?.hasSchedule == true) {
            days.getValue(d).outages.forEach {
                list += AbsInterval(d.atStartOfDay().plusMinutes(it.start.toLong()), d.atStartOfDay().plusMinutes(it.end.toLong()))
            }
            d = d.plusDays(1)
        }
        val merged = mutableListOf<AbsInterval>()
        for (iv in list.sortedBy { it.start }) {
            val last = merged.lastOrNull()
            if (last != null && !iv.start.isAfter(last.end)) {
                merged[merged.size - 1] = AbsInterval(last.start, maxOf(last.end, iv.end))
            } else merged += iv
        }
        return merged
    }

    /** End of the contiguous run of days that have a published schedule, starting at [from]. */
    private fun horizon(days: Map<LocalDate, DaySchedule>, from: LocalDate): LocalDateTime {
        var d = from
        while (days[d]?.hasSchedule == true) d = d.plusDays(1)
        return d.atStartOfDay()
    }

    fun compute(now: LocalDateTime, days: Map<LocalDate, DaySchedule>): Status {
        val today = days[now.toLocalDate()]
        if (today?.emergency == true) return Status(PowerState.EMERGENCY, null, null, null)
        if (today == null || !today.hasSchedule) return Status(PowerState.UNKNOWN, null, null, null)

        val abs = outagesAbsolute(days, now.toLocalDate())
        val end = horizon(days, now.toLocalDate())
        // An interval ending exactly at the horizon may continue into an unpublished day.
        fun known(t: LocalDateTime): LocalDateTime? = if (t.isBefore(end)) t else null

        val cur = abs.firstOrNull { !now.isBefore(it.start) && now.isBefore(it.end) }
        if (cur != null) {
            val until = known(cur.end)
            return Status(PowerState.OFF, until, until?.let { mins(now, it) }, until)
        }
        val next = abs.firstOrNull { it.start.isAfter(now) }
        if (next != null) {
            return Status(PowerState.ON, next.start, mins(now, next.start), known(next.end))
        }
        return Status(PowerState.ON, null, null, null)
    }

    private fun mins(a: LocalDateTime, b: LocalDateTime): Long = Duration.between(a, b).toMinutes()

    /** "2 год 15 хв" */
    fun humanDuration(min: Long): String {
        val h = min / 60
        val m = min % 60
        return when {
            h == 0L -> "$m хв"
            m == 0L -> "$h год"
            else -> "$h год $m хв"
        }
    }
}
