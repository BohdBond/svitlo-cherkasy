package ua.svitlo.core

import java.time.LocalDate

object Selector {
    /** Applies posts oldest-first; a newer schedule replaces an older one for the same date. */
    fun build(posts: List<SourcePost>, queue: String, dates: Set<LocalDate>): Map<LocalDate, DaySchedule> {
        val res = mutableMapOf<LocalDate, DaySchedule>()
        for (p in posts.sortedBy { it.publishedAt }) {
            val postDate = p.publishedAt.atZone(KYIV).toLocalDate()
            for (f in ScheduleParser.parse(p.text, queue, postDate)) {
                if (f.date !in dates) continue
                val prev = res[f.date]
                res[f.date] = when (f) {
                    is PostFact.Schedule -> DaySchedule(f.date, f.outages, true, false, p.id, p.publishedAt)
                    is PostFact.NoOutages -> DaySchedule(f.date, emptyList(), true, false, p.id, p.publishedAt)
                    is PostFact.Emergency -> (prev ?: DaySchedule(f.date, emptyList(), false, false, p.id, p.publishedAt))
                        .copy(emergency = true, sourceId = p.id, publishedAt = p.publishedAt)
                    is PostFact.EmergencyOver -> prev?.copy(emergency = false, sourceId = p.id, publishedAt = p.publishedAt)
                        ?: continue
                }
            }
        }
        return res
    }

    /** Keeps previously stored days whose date is not covered by fresh results. */
    fun mergeWithStored(
        fresh: Map<LocalDate, DaySchedule>,
        stored: Map<LocalDate, DaySchedule>,
    ): Map<LocalDate, DaySchedule> {
        val out = stored.toMutableMap()
        for ((d, s) in fresh) {
            val old = out[d]
            if (old == null || !s.publishedAt.isBefore(old.publishedAt)) out[d] = s
        }
        return out
    }
}
