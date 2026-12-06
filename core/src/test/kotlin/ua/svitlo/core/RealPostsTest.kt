package ua.svitlo.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** Texts copied from real channel posts (screenshots of 5-6 Dec 2026). */
class RealPostsTest {
    private val dec5 = LocalDate.of(2026, 12, 5)
    private val dec6 = LocalDate.of(2026, 12, 6)
    private val expected41 = listOf(Interval(480, 600), Interval(780, 960), Interval(1140, 1320))

    private val newsCherkassy = """
        🔴 6 грудня з 00:00 до 24:00
        у Черкаській області будуть застосовані графіки погодинних відключень

        1.1 05:00 - 08:00, 12:00 - 14:00, 17:00 - 20:00

        1.2 01:00 - 03:00, 12:00 - 15:00, 18:00 - 21:00

        2.1 00:00 - 02:00, 06:00 - 08:00, 12:00 - 14:00, 17:00 - 20:00

        2.2 01:00 - 03:00, 07:00 - 09:00, 19:00 - 21:00

        3.1 02:00 - 04:00, 08:00 - 10:00, 13:00 - 16:00, 18:00 - 21:00

        3.2 03:00 - 05:00, 08:00 - 11:00, 14:00 - 17:00

        4.1 08:00 - 10:00, 13:00 - 16:00, 19:00 - 22:00

        4.2 03:00 - 05:00, 09:00 - 11:00, 14:00 - 17:00, 21:00 - 23:00

        5.1 04:00 - 06:00, 10:00 - 12:00, 16:00 - 18:00, 21:00 - 23:00

        5.2 00:00 - 01:00, 05:00 - 07:00, 11:00 - 13:00, 16:00 - 19:00, 23:00 - 24:00

        6.1 10:00 - 12:00, 15:00 - 18:00, 21:00 - 24:00
    """.trimIndent()

    private val eCherkasy = """
        Графік відключень світла на завтра на Черкащині.

        ◾️ 1.1 – 05:00-08:00, 12:00-14:00, 17:00-20:00;
        ◾️ 1.2 – 01:00-03:00, 12:00-15:00, 18:00-21:00;

        ◾️ 2.1 – 00:00-02:00, 06:00-08:00, 12:00-14:00, 17:00-20:00;
        ◾️ 2.2 – 01:00-03:00, 07:00-09:00, 19:00-21:00;

        ◾️ 3.1 – 02:00-04:00, 08:00-10:00, 13:00-16:00, 18:00-21:00;
        ◾️ 3.2 – 03:00-05:00, 08:00-11:00, 14:00-17:00;

        ◾️ 4.1 – 08:00-10:00, 13:00-16:00, 19:00-22:00;
        ◾️ 4.2 – 03:00-05:00, 09:00-11:00, 14:00-17:00, 21:00-23:00;

        ◾️ 5.1 – 04:00-06:00, 10:00-12:00, 16:00-18:00, 21:00-23:00;
        ◾️ 5.2 – 00:00-01:00, 05:00-07:00, 11:00-13:00, 16:00-19:00, 23:00-24:00;

        ◾️ 6.1 – 10:00-12:00, 15:00-18:00, 21:00-24:00;
    """.trimIndent()

    @Test
    fun newsCherkassy() {
        assertEquals(listOf(PostFact.Schedule(dec6, expected41)), ScheduleParser.parse(newsCherkassy, "4.1", dec5))
    }

    @Test
    fun eCherkasyTomorrow() {
        assertEquals(listOf(PostFact.Schedule(dec6, expected41)), ScheduleParser.parse(eCherkasy, "4.1", dec5))
    }

    @Test
    fun oblenergoUrl() {
        assertEquals(
            "https://www.cherkasyoblenergo.com/media/hrafik-pohodynnykh-vidklyuchen-hpv-na-5-hrudnya",
            WebTemplateSource("https://www.cherkasyoblenergo.com/media/hrafik-pohodynnykh-vidklyuchen-hpv-na-{d}-{monthH}").urlFor(dec5),
        )
    }

    @Test
    fun telegramHtml() {
        val html = """
            <div class="tgme_widget_message_wrap"><div class="tgme_widget_message" data-post="news_chrkssy/43110">
            <div class="tgme_widget_message_text"><b>6 грудня з 00:00 до 24:00</b><br>у Черкаській області
            <blockquote>4.1 08:00 - 10:00, 13:00 - 16:00,<br>19:00 - 22:00<br><br>4.2 03:00 - 05:00<br>5.1 04:00 - 06:00<br>6.1 10:00 - 12:00</blockquote></div>
            <a class="tgme_widget_message_date" href="#"><time datetime="2026-12-05T16:40:00+00:00">18:40</time></a>
            </div></div>
        """.trimIndent()
        val posts = TelegramSource("news_chrkssy").parse(org.jsoup.Jsoup.parse(html))
        assertEquals("t.me/news_chrkssy/43110", posts.single().id)
        assertEquals(listOf(PostFact.Schedule(dec6, expected41)), ScheduleParser.parse(posts.single().text, "4.1", dec5))
    }
}
