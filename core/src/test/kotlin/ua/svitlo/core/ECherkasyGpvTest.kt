package ua.svitlo.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class ECherkasyGpvTest {
    @Test
    fun gpvForTomorrow() {
        val t = """
            💡З’явився графік відключень на завтра для Черкащини.

            ГПВ для області:
            1.1 05:00 - 07:00, 11:00 - 14:00, 17:00 - 20:00;
            1.2 07:00 - 09:00, 12:00 - 15:00, 18:00 - 21:00;
            2.1 05:00 - 07:00, 11:00 - 14:00, 17:00 - 20:00, 23:00 - 24:00;
            4.1 07:00 - 10:00, 13:00 - 16:00, 19:00 - 22:00;
            4.2 03:00 - 05:00, 09:00 - 11:00, 14:00 - 17:00, 20:00 - 23:00;
            6.2 00:00 - 01:00, 11:00 - 13:00, 16:00 - 19:00.

            єЧеркаси💡підписатись
        """.trimIndent()
        assertEquals(
            listOf(PostFact.Schedule(LocalDate.of(2026, 12, 7), listOf(Interval(420, 600), Interval(780, 960), Interval(1140, 1320)))),
            ScheduleParser.parse(t, "4.1", LocalDate.of(2026, 12, 6)),
        )
    }
}
