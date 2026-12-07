package ua.svitlo.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ParserTest {
    private val dec6 = LocalDate.of(2026, 12, 6)

    private val queueFirst = """
        ⚡️Графік погодинних відключень на 7 грудня для Черкащини
        Черга 1: 1.1 – 00:00-02:00, 06:00-09:00
        1.2 – 02:00-04:00
        Черга 4:
        4.1 – 02:00-04:00, 08:00-10:00, 13:00–16:00, 19:00-22:00
        4.2 – 04:00-06:00
        5.1 – 10:00-12:00
    """.trimIndent()

    private val timeFirst = """
        Черкасиобленерго: графік на завтра
        00:00-02:00 — 1.1, 2.2, 3.1
        02:00-04:00 — 1.2, 4.1
        08:00-10:00 — 4.1, 6.2
        20:00-24:00 — 4.1, 5.1
    """.trimIndent()

    @Test
    fun queueFirstLayout() {
        val f = ScheduleParser.parse(queueFirst, "4.1", dec6)
        assertEquals(
            listOf(PostFact.Schedule(LocalDate.of(2026, 12, 7),
                listOf(Interval(120, 240), Interval(480, 600), Interval(780, 960), Interval(1140, 1320)))),
            f,
        )
    }

    @Test
    fun timeFirstLayoutAndTomorrow() {
        val f = ScheduleParser.parse(timeFirst, "4.1", dec6)
        assertEquals(
            listOf(PostFact.Schedule(LocalDate.of(2026, 12, 7),
                listOf(Interval(120, 240), Interval(480, 600), Interval(1200, 1440)))),
            f,
        )
    }

    @Test
    fun zDoFormatAndDotTimes() {
        val t = "Оновлений графік на сьогодні. Підчерга 4.1: з 08.00 до 11.00, з 17:00 до 00:00. Підчерга 4.2: з 11:00 до 14:00"
        val f = ScheduleParser.parse(t, "4.1", dec6)
        assertEquals(listOf(PostFact.Schedule(dec6, listOf(Interval(480, 660), Interval(1020, 1440)))), f)
    }

    @Test
    fun sharedGroup() {
        val t = "Графік на 6 грудня. Черги 4.1 і 4.2: 10:00-12:00. Черга 5.1: 12:00-14:00"
        assertEquals(listOf(PostFact.Schedule(dec6, listOf(Interval(600, 720)))), ScheduleParser.parse(t, "4.1", dec6))
        assertEquals(listOf(PostFact.Schedule(dec6, listOf(Interval(720, 840)))), ScheduleParser.parse(t, "5.1", dec6))
    }

    @Test
    fun yearRollover() {
        assertEquals(LocalDate.of(2027, 1, 1), ScheduleParser.targetDate("Графік на 1 січня", LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun emergencyAndCancel() {
        val e = "На Черкащині застосовано аварійні відключення. Графіки не діють."
        assertEquals(listOf<PostFact>(PostFact.Emergency(dec6)), ScheduleParser.parse(e, "4.1", dec6))
        val c = "Черкасиобленерго: аварійні відключення скасовано, діють графіки."
        assertEquals(listOf<PostFact>(PostFact.EmergencyOver(dec6)), ScheduleParser.parse(c, "4.1", dec6))
    }

    @Test
    fun irrelevantNews() {
        assertTrue(ScheduleParser.parse("У Черкасах відкрили новий сквер о 12:00-14:00", "4.1", dec6).isEmpty())
    }

    @Test
    fun selectorNewestWinsAndStatus() {
        val t0 = Instant.parse("2026-12-05T18:00:00Z")
        val posts = listOf(
            SourcePost("a", queueFirst.replace("7 грудня", "6 грудня"), t0),
            SourcePost("b", "Зміни у графіку на 6 грудня! 4.1 – 12:00-15:00, 21:00-24:00. 4.2 – 01:00-02:00. 5.1 – 03:00-04:00. 6.1 – 05:00-06:00", t0.plusSeconds(3600 * 15)),
            SourcePost("c", timeFirst, t0.plusSeconds(3600 * 16)),
        )
        val days = Selector.build(posts, "4.1", setOf(dec6, dec6.plusDays(1)))
        assertEquals("b", days.getValue(dec6).sourceId)
        assertEquals(listOf(Interval(720, 900), Interval(1260, 1440)), days.getValue(dec6).outages)

        val on = StatusCalc.compute(LocalDateTime.of(2026, 12, 6, 11, 45), days)
        assertEquals(PowerState.ON, on.state)
        assertEquals(LocalDateTime.of(2026, 12, 6, 12, 0), on.until)
        assertEquals(15L, on.minutesLeft)

        // 21:00 today .. 00:00 tomorrow merges with nothing (tomorrow starts at 02:00), so OFF until 00:00.
        val off = StatusCalc.compute(LocalDateTime.of(2026, 12, 6, 22, 0), days)
        assertEquals(PowerState.OFF, off.state)
        assertEquals(LocalDateTime.of(2026, 12, 7, 0, 0), off.until)
    }

    @Test
    fun overnightMerge() {
        val t0 = Instant.parse("2026-12-06T10:00:00Z")
        val days = Selector.build(
            listOf(
                SourcePost("x", "Графік на 6 грудня: 4.1 – 22:00-24:00; 4.2 – 01:00-02:00; 5.1 – 03:00-04:00; 6.1 – 05:00-06:00", t0),
                SourcePost("y", "Графік на 7 грудня: 4.1 – 00:00-03:00; 4.2 – 05:00-06:00; 5.1 – 07:00-08:00; 6.1 – 09:00-10:00", t0),
            ),
            "4.1", setOf(dec6, dec6.plusDays(1)),
        )
        val s = StatusCalc.compute(LocalDateTime.of(2026, 12, 6, 23, 0), days)
        assertEquals(PowerState.OFF, s.state)
        assertEquals(LocalDateTime.of(2026, 12, 7, 3, 0), s.until)
    }
}
