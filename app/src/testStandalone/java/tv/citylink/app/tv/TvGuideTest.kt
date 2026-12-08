package tv.citylink.app.tv

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class TvGuideTest {
    @Test
    fun matchesPlaylistGuideNameAndFindsTheLiveAndUpcomingProgrammes() {
        val channel = TvChannel("Пятый", "Эфирные", "http://example.com/live.m3u8", "5 канал")
        val guide = parseTvGuide(feed.byteInputStream(), now)
        val window = guide.schedule(channel, now)

        assertEquals("В эфире", window.current?.title)
        assertEquals("Описание передачи", window.current?.description)
        assertEquals(Instant.parse("2026-11-22T17:00:00Z"), window.current?.start)
        assertEquals("Далее", window.next?.title)
        assertEquals(0.5f, requireNotNull(window.current).elapsedFraction(now), 0.001f)
        assertEquals("Далее", guide.schedule(channel, Instant.parse("2026-11-22T18:00:00Z")).current?.title)
    }

    @Test
    fun leavesUnmatchedOrAmbiguousChannelsWithoutSchedule() {
        val guide = parseTvGuide(feed.byteInputStream(), now)
        assertNull(guide.schedule(TvChannel("Другой", "Кино", "http://example.com/1"), now).current)
        assertNull(guide.schedule(TvChannel("НТВ", "Эфирные", "http://example.com/2"), now).current)
    }

    @Test
    fun usesTheRenTvScheduleForNikaPlusWhenTheGuideHasNoSeparateEntry() {
        val channel = TvChannel("РЕН-ТВ Ника Плюс", "Эфирные", "http://example.com/ren-tv-nika-plus")
        val guide = parseTvGuide(feed.byteInputStream(), now)

        assertEquals("Эфир РЕН ТВ", guide.schedule(channel, now).current?.title)
    }

    @Test
    fun prefersASeparateNikaPlusScheduleIfTheGuideProvidesOne() {
        val channel = TvChannel("РЕН-ТВ Ника Плюс", "Эфирные", "http://example.com/ren-tv-nika-plus")
        val separateFeed = feed.replace(
            "</tv>",
            """
                <channel id="nika"><display-name>РЕН-ТВ Ника Плюс</display-name></channel>
                <programme start="20261122200000 +0300" stop="20261122210000 +0300" channel="nika">
                  <title>Местная программа</title>
                </programme>
              </tv>
            """.trimIndent(),
        )
        val guide = parseTvGuide(separateFeed.byteInputStream(), now)

        assertEquals("Местная программа", guide.schedule(channel, now).current?.title)
    }

    @Test
    fun parsedCachePreservesTheProgrammeLookup() {
        val channel = TvChannel("Пятый", "Эфирные", "http://example.com/live.m3u8", "5 канал")
        val guide = parseTvGuide(feed.byteInputStream(), now)

        val restored = Json.decodeFromString(TvGuide.serializer(), Json.encodeToString(TvGuide.serializer(), guide))
        assertEquals(guide.schedule(channel, now), restored.schedule(channel, now))
    }

    @Test
    fun checksGuideDateAndActualProgrammeCoverage() {
        val guide = parseTvGuide(feed.byteInputStream(), now)
        assertTrue(isTvGuideFresh(guide, now.minusSeconds(90), now))
        assertFalse(isTvGuideFresh(guide, now.minusSeconds(7 * 3600), now))
        assertFalse(isTvGuideFresh(guide, now, Instant.parse("2026-11-22T20:00:00Z")))

        val afterMidnight = Instant.parse("2026-11-22T21:01:00Z")
        assertTrue(guide.covers(afterMidnight))
        assertFalse(isTvGuideFresh(guide, afterMidnight.minusSeconds(120), afterMidnight))
    }

    private companion object {
        val now = Instant.parse("2026-11-22T17:30:00Z")
        val feed = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE tv SYSTEM "https://unreachable.example/xmltv.dtd">
            <tv>
              <channel id="five"><display-name>Пятый Канал</display-name></channel>
              <channel id="ntv"><display-name>НТВ</display-name></channel>
              <channel id="ntv-other"><display-name>нтв</display-name></channel>
              <channel id="ren"><display-name>РЕН ТВ</display-name></channel>
              <programme start="20261122210000 +0300" stop="20261122220000 +0300" channel="five">
                <title>Далее</title>
              </programme>
              <programme start="20261122200000 +0300" stop="20261122210000 +0300" channel="five">
                <title>В эфире</title>
                <desc>Описание передачи</desc>
              </programme>
              <programme start="20261122200000 +0300" stop="20261122210000 +0300" channel="ntv">
                <title>Другая версия канала</title>
              </programme>
              <programme start="20261122200000 +0300" stop="20261122210000 +0300" channel="ren">
                <title>Эфир РЕН ТВ</title>
              </programme>
              <programme start="20261122235900 +0300" stop="20261123010000 +0300" channel="five">
                <title>Ночная программа</title>
              </programme>
            </tv>
        """.trimIndent()
    }
}
