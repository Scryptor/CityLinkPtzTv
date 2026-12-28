package tv.citylink.app.data

import org.junit.Assert.*
import org.junit.Test
import tv.citylink.app.data.api.dto.ContentDto

class ListImportTest {
    @Test fun numberedTextPreservesOrderNotesSeasonsAndNumbersInsideTitles() {
        val data = parseListText("\uFEFF# Вечер\n1. 1917 (2019)\n2) Локи — сезон 2 (2023) | После Стражей\nТор (2011)")
        assertEquals("Вечер",data.name)
        assertEquals(listOf("1917","Локи","Тор"),data.rows.map { it.title })
        assertEquals(2023,data.rows[1].year)
        assertEquals(2,data.rows[1].season)
        assertEquals("После Стражей",data.rows[1].note)
        assertEquals("2001 год: Космическая одиссея",parseListText("2001 год: Космическая одиссея (1968)").rows.single().title)
    }

    @Test fun pdfTableIgnoresHeadersFootnotesAndOriginalPositions() {
        val data = parseListText("""
            MARVEL / КОРОТКИЙ СПИСОК
            № НАЗВАНИЕ ГОД ИЗ 137
            12    Человек-муравей и Оса     2018     № 53
            Оставь сцены в титрах до «Войны бесконечности».
            15 Локи — сезон 1 2021 № 60
            16 Ванда/Вижн — мини-сериал 2021 № 61
            22 Локи — сезон 2 2023 № 94
            Перед № 26 посмотри ещё один фильм (2003).
        """.trimIndent())
        assertEquals(listOf("Человек-муравей и Оса","Локи","Ванда/Вижн","Локи"),data.rows.map { it.title })
        assertEquals(listOf(null,1,null,2),data.rows.map { it.season })
        assertTrue(data.rows.first().note.contains("титрах"))
        assertEquals("serial", data.rows[2].site)
    }

    @Test fun laterSeasonsDoNotInheritTheYearOfTheSeriesPremiere() {
        val series = ContentDto(sourceId = 3, sourceSite = "serial", title = "Локи", year = 2021)
        assertEquals(2021, series.listTitle(1).displayYear)
        assertEquals(0, series.listTitle(2).displayYear)
        assertEquals(0, ImportRow("Локи", season = 2).linked(series).displayYear)
        val linked = ImportRow("Локи", 2023, 2).linked(series)
        assertEquals(2023, linked.displayYear)
        assertTrue(linked.matches(series))
        assertEquals("Локи · Дополнительно", series.listTitle(0).label)
    }

    @Test fun ambiguousTitlesOrWrongYearRequireAnExplicitChoice() {
        val a = ContentDto(sourceId=1, sourceSite="video", title="Мстители", year=1998)
        val b = a.copy(sourceId=2,year=2012)
        assertNull(ImportRow("Мстители").match(listOf(a,b)))
        assertEquals(b,ImportRow("Мстители",2012).match(listOf(a,b)))
        assertNull(ImportRow("Мстители",2012).match(listOf(a)))
        assertNull(ImportRow("Тор").match(listOf(a.copy(title="Тор: Рагнарёк"))))
        val loki = a.copy(title="Локи",sourceSite="serial",year=2021)
        assertEquals(loki,ImportRow("Локи",2023,2).match(listOf(loki,a.copy(title="Локи"))))
        assertNull(ImportRow("Локи",2023,2).match(listOf(loki,loki.copy(sourceId=5))))
    }

    @Test fun neverSilentlyTruncateLargeOrEmptyInput() {
        assertThrows(IllegalArgumentException::class.java) { parseListText("  \n") }
        assertThrows(IllegalArgumentException::class.java) { parseListText("Тор\n".repeat(501)) }
        assertThrows(IllegalArgumentException::class.java) { parseListText("a".repeat(150_000)) }
        assertThrows(IllegalArgumentException::class.java) { parseListText("# Список\nТор (2011)\n| пустая строка") }
    }
}
