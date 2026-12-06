package ua.svitlo.core

import java.time.LocalDate
import java.time.MonthDay

/**
 * Extracts outage hours for one sub-queue ("4.1") from free-form Ukrainian text.
 *
 * Supported layouts (newlines are not significant):
 *  A) queue first:  "4.1 – 02:00-04:00, 08:00-10:00"   /  "Підчерга 4.1: з 02:00 до 04:00"
 *  B) time first:   "02:00-04:00 — 1.1, 4.1, 5.2"
 * The layout is chosen by the last token: a post in layout A ends with a time range,
 * a post in layout B ends with a queue number.
 */
object ScheduleParser {

    private val MONTHS = listOf(
        "січня", "лютого", "березня", "квітня", "травня", "червня",
        "липня", "серпня", "вересня", "жовтня", "листопада", "грудня",
    )

    private const val H = """([01]?\d|2[0-4])[\:.]([0-5]\d)"""
    private val RANGE = """(?<![\d\:.])$H\s*(?:-|до|по)\s*$H(?![\d\:])"""
    private val QUEUE = """(?<![\d.\:])([1-6])\.([12])(?!\d)"""
    private val TOKEN_RE = Regex("$RANGE|$QUEUE")

    private val DATE_WORD_RE = Regex(
        """(?<!\d)(\d{1,2})\s+(${MONTHS.joinToString("|")})""",
        RegexOption.IGNORE_CASE,
    )
    private val DATE_NUM_RE = Regex("""(?<![\d.\:])(\d{1,2})\.(\d{2})(?:\.(\d{2}|\d{4}))?(?![\d\:])""")

    private val REGION_RE = Regex("""черкас|черкащин|обленерго""", RegexOption.IGNORE_CASE)
    private val EMERGENCY_RE = Regex("""аварійн\S*\s+(?:\S+\s+){0,2}?(?:відключ|знеструм)""", RegexOption.IGNORE_CASE)
    private val CANCEL_RE = Regex("""скасова|завершен|припинен|відновлен\S*\s+(?:дія|застосування)\s+графік""", RegexOption.IGNORE_CASE)
    private val NO_OUTAGES_RE = Regex(
        """(?:відключен\S*|знеструмлен\S*)\s+(?:\S+\s+){0,2}?не\s+(?:буде|прогнозу|плану|заплановано|застосовув)|графік\S*\s+(?:\S+\s+){0,2}?не\s+застосовуватим""",
        RegexOption.IGNORE_CASE,
    )

    private sealed class Tok {
        data class Range(val iv: Interval) : Tok()
        data class Queue(val q: String) : Tok()
    }

    private fun normalize(text: String): String = text
        .replace('–', '-').replace('—', '-').replace('‒', '-').replace('−', '-')
        .replace(' ', ' ')

    private fun tokens(text: String): List<Tok> = TOKEN_RE.findAll(text).mapNotNull { m ->
        val g = m.groupValues
        if (g[1].isNotEmpty()) {
            val s = g[1].toInt() * 60 + g[2].toInt()
            var e = g[3].toInt() * 60 + g[4].toInt()
            if (e == 0) e = 1440
            if (s < e && s < 1440 && e <= 1440) Tok.Range(Interval(s, e)) else null
        } else {
            Tok.Queue("${g[5]}.${g[6]}")
        }
    }.toList()

    /** queue -> outage intervals, for every queue found in the text. */
    fun extractAll(text: String): Map<String, List<Interval>> {
        var toks = tokens(normalize(text))
        if (toks.isEmpty()) return emptyMap()
        if (toks.last() is Tok.Queue) toks = toks.reversed()  // layout B -> same walk as A
        val out = linkedMapOf<String, MutableList<Interval>>()
        val group = mutableSetOf<String>()
        var lastWasRange = false
        for (t in toks) {
            when (t) {
                is Tok.Queue -> {
                    if (lastWasRange) group.clear()
                    group += t.q
                    out.getOrPut(t.q) { mutableListOf() }
                    lastWasRange = false
                }
                is Tok.Range -> {
                    group.forEach { out.getValue(it) += t.iv }
                    lastWasRange = true
                }
            }
        }
        return out.mapValues { (_, v) -> merge(v) }
    }

    fun merge(list: List<Interval>): List<Interval> {
        val sorted = list.sortedBy { it.start }
        val res = mutableListOf<Interval>()
        for (iv in sorted) {
            val last = res.lastOrNull()
            if (last != null && iv.start <= last.end) {
                res[res.size - 1] = Interval(last.start, maxOf(last.end, iv.end))
            } else res += iv
        }
        return res
    }

    /** Date the post is about; falls back to the post's own (Kyiv) date. */
    fun targetDate(text: String, postDate: LocalDate): LocalDate {
        val t = normalize(text)
        DATE_WORD_RE.find(t)?.let { m ->
            val day = m.groupValues[1].toInt()
            val month = MONTHS.indexOf(m.groupValues[2].lowercase()) + 1
            nearest(day, month, postDate)?.let { return it }
        }
        val lower = t.lowercase()
        if (Regex("""(?<!\p{L})завтра(?!\p{L})""").containsMatchIn(lower)) return postDate.plusDays(1)
        if (Regex("""(?<!\p{L})сьогодні(?!\p{L})""").containsMatchIn(lower)) return postDate
        val noTimes = t.replace(Regex(RANGE), " ")
        DATE_NUM_RE.find(noTimes)?.let { m ->
            nearest(m.groupValues[1].toInt(), m.groupValues[2].toInt(), postDate)?.let { return it }
        }
        return postDate
    }

    private fun nearest(day: Int, month: Int, ref: LocalDate): LocalDate? {
        if (month !in 1..12) return null
        val md = runCatching { MonthDay.of(month, day) }.getOrNull() ?: return null
        return listOf(ref.year - 1, ref.year, ref.year + 1)
            .mapNotNull { y -> runCatching { md.atYear(y) }.getOrNull() }
            .minByOrNull { kotlin.math.abs(it.toEpochDay() - ref.toEpochDay()) }
    }

    /** Facts a post states about [queue]; empty if the post is irrelevant. */
    fun parse(text: String, queue: String, postDate: LocalDate): List<PostFact> {
        val date = targetDate(text, postDate)
        val all = extractAll(text)
        val withRanges = all.filterValues { it.isNotEmpty() }
        val regional = REGION_RE.containsMatchIn(text)
        val facts = mutableListOf<PostFact>()

        val mine = withRanges[queue]
        if (mine != null && (withRanges.size >= 4 || text.contains("черг", ignoreCase = true))) {
            facts += PostFact.Schedule(date, mine)
        } else if (mine == null && withRanges.size >= 8) {
            // Full table published and our queue is not in it: no outages for us.
            facts += PostFact.Schedule(date, emptyList())
        }

        if (regional) {
            val emergency = EMERGENCY_RE.containsMatchIn(text)
            if (emergency && CANCEL_RE.containsMatchIn(text)) facts += PostFact.EmergencyOver(date)
            else if (emergency && facts.isEmpty()) facts += PostFact.Emergency(date)
            if (facts.isEmpty() && NO_OUTAGES_RE.containsMatchIn(text)) facts += PostFact.NoOutages(date)
        }
        return facts
    }
}
