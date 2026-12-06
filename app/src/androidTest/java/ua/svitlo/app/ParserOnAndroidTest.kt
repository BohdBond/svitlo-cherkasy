package ua.svitlo.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import ua.svitlo.core.Interval
import ua.svitlo.core.PostFact
import ua.svitlo.core.ScheduleParser
import java.time.LocalDate

/** Runs the parser on Android's own regex engine (ICU), which differs from the JVM's. */
@RunWith(AndroidJUnit4::class)
class ParserOnAndroidTest {
    @Test
    fun parsesRealPost() {
        val text = "Графік відключень світла на завтра на Черкащині.\n" +
            "◾️ 4.1 – 08:00-10:00, 13:00-16:00, 19:00-22:00;\n◾️ 4.2 – 03:00-05:00;\n" +
            "◾️ 5.1 – 04:00-06:00;\n◾️ 6.1 – 10:00-12:00;"
        val f = try {
            ScheduleParser.parse(text, "4.1", LocalDate.of(2026, 12, 5))
        } catch (t: Throwable) {
            var c: Throwable? = t
            val chain = StringBuilder()
            while (c != null) { chain.append(c.javaClass.name).append(": ").append(c.message).append(" | "); c = c.cause }
            throw AssertionError("parser init failed: $chain", t)
        }
        assertEquals(
            listOf(PostFact.Schedule(LocalDate.of(2026, 12, 6),
                listOf(Interval(480, 600), Interval(780, 960), Interval(1140, 1320)))),
            f,
        )
    }
}
