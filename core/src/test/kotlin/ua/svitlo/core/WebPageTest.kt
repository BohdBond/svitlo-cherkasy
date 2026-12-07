package ua.svitlo.core

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class WebPageTest {
    @Test
    fun shownTime() {
        assertEquals(
            Instant.parse("2026-12-05T07:28:00Z"),
            WebPage.shownTime("Оновлено графік погодинних відключень (ГПВ) на 5 грудня 05.12.2026 09:28 Графік ..."),
        )
    }
}
