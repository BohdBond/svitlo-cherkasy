package ua.svitlo.core

import java.time.LocalDate

/**
 * Manual/CI check against the real sources (network). Prints GitHub Actions annotations.
 * Run: ./gradlew :core:liveCheck
 */
fun main() {
    try { live() } catch (t: Throwable) { println("::error::liveCheck crashed: $t"); t.printStackTrace() }
}

private fun live() {
    val today = LocalDate.now(KYIV)
    val dates = listOf(today, today.plusDays(1))
    val sources = listOf(
        "https://www.cherkasyoblenergo.com/media/hrafik-pohodynnykh-vidklyuchen-hpv-na-{d}-{monthH}",
        "list https://www.cherkasyoblenergo.com/media hpv",
        "https://uapress.info/{yyyy}/{mm}/{dd}/grafik-vidklyuchennya-svitla-cherkasy-{d}-{month}-{yyyy}/",
    )
    fun note(s: String) = println("::notice::" + s.replace("\n", " ⏎ ").take(900))
    for (c in listOf("news_chrkssy")) {
        val r = Fetcher.fetchAll(listOf(c), emptyList(), dates)
        note("t.me/$c posts=${r.posts.size} errors=${r.errors}")
        r.posts.filter { ScheduleParser.parse(it.text, "4.1", it.publishedAt.atZone(KYIV).toLocalDate()).isNotEmpty() }
            .forEach { note("${it.id} ${it.publishedAt} -> ${ScheduleParser.parse(it.text, "4.1", it.publishedAt.atZone(KYIV).toLocalDate())}") }
    }
    for (s in sources) {
        val r = Fetcher.fetchAll(emptyList(), listOf(s), dates)
        note("$s posts=${r.posts.size} errors=${r.errors}")
        r.posts.forEach { p ->
            note("${p.id} ${p.publishedAt} -> ${ScheduleParser.parse(p.text, "4.1", p.publishedAt.atZone(KYIV).toLocalDate())}")
            note("text: " + p.text.replace(Regex("\\s+"), " ").take(600))
        }
    }
    val all = Fetcher.fetchAll(listOf("news_chrkssy"), sources, dates)
    note("RESULT 4.1: " + Selector.build(all.posts, "4.1", dates.toSet()))
}
