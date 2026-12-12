package com.micmax.ascolta

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Il pacchetto Musica: indirizzi, cronologie locali, ripresa, fissati, diagnostica annunci, comandi. */
class MusicTest {
    @Test fun shortcuts() {
        val urls = MusicLinks.SHORTCUTS.map { it.second }
        assertTrue(urls.contains("https://music.youtube.com/library"))
        assertTrue(urls.contains("https://music.youtube.com/library/playlists"))
        assertTrue(urls.contains("https://music.youtube.com/playlist?list=LM"))
        assertTrue(urls.contains("https://music.youtube.com/history"))
        assertTrue(urls.contains("https://music.youtube.com/explore"))
        assertTrue(urls.all { MusicLinks.isRestorable(it) })
    }

    @Test fun searchUrl() {
        assertEquals("https://music.youtube.com/search?q=mina%20se%20telefonando", MusicLinks.searchUrl("  mina se telefonando "))
        assertEquals("https://music.youtube.com/search?q=citt%C3%A0%20%26%20sole", MusicLinks.searchUrl("città & sole"))
    }

    @Test fun radioUrl() {
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk&list=RDAMVMabcdefghijk", MusicLinks.radioUrl("abcdefghijk"))
        assertNull(MusicLinks.radioUrl("corto"))
        assertNull(MusicLinks.radioUrl(""))
    }

    @Test fun normalizeDeepLinks() {
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk&list=PL123",
            MusicLinks.normalize("https://music.youtube.com/watch?v=abcdefghijk&list=PL123"))
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk",
            MusicLinks.normalize("https://www.youtube.com/watch?v=abcdefghijk&t=42"))
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk&list=PL123",
            MusicLinks.normalize("https://m.youtube.com/watch?v=abcdefghijk&list=PL123"))
        assertEquals("https://music.youtube.com/watch?v=abcdefghijk",
            MusicLinks.normalize("https://youtu.be/abcdefghijk?si=xyz"))
        assertEquals("https://music.youtube.com/library", MusicLinks.normalize("http://music.youtube.com/library"))
        assertNull(MusicLinks.normalize("https://www.youtube.com/feed/subscriptions"))
        assertNull(MusicLinks.normalize("https://example.com/watch?v=abcdefghijk"))
        assertNull(MusicLinks.normalize("non un indirizzo"))
        assertNull(MusicLinks.normalize(null))
    }

    @Test fun restorablePages() {
        assertTrue(MusicLinks.isRestorable("https://music.youtube.com/watch?v=abcdefghijk"))
        assertTrue(MusicLinks.isRestorable("https://music.youtube.com/library"))
        assertFalse(MusicLinks.isRestorable("https://accounts.google.com/signin"))
        assertFalse(MusicLinks.isRestorable("https://consent.youtube.com/m"))
        assertFalse(MusicLinks.isRestorable("https://music.youtube.com/signin"))
        assertFalse(MusicLinks.isRestorable(null))
    }

    @Test fun searchHistoryDedupAndLimit() {
        var list = emptyList<String>()
        list = MusicHistory.addSearch(list, "Mina")
        list = MusicHistory.addSearch(list, "  mina  ")
        list = MusicHistory.addSearch(list, "Battisti   live")
        assertEquals(listOf("Battisti live", "mina"), list)
        assertEquals(list, MusicHistory.addSearch(list, "   "))
        repeat(20) { list = MusicHistory.addSearch(list, "ricerca $it") }
        assertEquals(MusicHistory.MAX_SEARCHES, list.size)
        assertEquals("ricerca 19", list.first())
    }

    @Test fun recentTracksDedup() {
        val a = MusicRecent("Canzone", "Artista", "https://music.youtube.com/watch?v=abcdefghijk", null, 1)
        val b = MusicRecent("Canzone (live)", "Artista", "https://music.youtube.com/watch?v=abcdefghijk&list=PL1", null, 2)
        val c = MusicRecent("Altra", "Altro", "https://music.youtube.com/watch?v=12345678901", null, 3)
        val list = MusicHistory.addRecent(MusicHistory.addRecent(MusicHistory.addRecent(emptyList(), a), b), c)
        assertEquals(listOf("Altra", "Canzone (live)"), list.map { it.title })
        assertEquals(list, MusicHistory.addRecent(list, MusicRecent("", "X", "https://music.youtube.com/watch?v=abcdefghijk")))
        assertEquals(list, MusicHistory.addRecent(list, MusicRecent("X", "Y", "https://example.com/x")))
    }

    @Test fun pinsDedupAndLabels() {
        var list = MusicHistory.addPin(emptyList(), MusicPin("", "https://music.youtube.com/playlist?list=LM"))
        assertEquals("Brani piaciuti", list.first().title)
        list = MusicHistory.addPin(list, MusicPin("La mia playlist", "https://music.youtube.com/playlist?list=PL9"))
        list = MusicHistory.addPin(list, MusicPin("Piaciuti", "https://music.youtube.com/playlist?list=LM"))
        assertEquals(2, list.size)
        assertEquals("Piaciuti", list.first().title)
        assertEquals(list, MusicHistory.addPin(list, MusicPin("X", "https://accounts.google.com/signin")))
    }

    @Test fun serializationRoundTrips() {
        val searches = listOf("mina", "battisti")
        assertEquals(searches, MusicStore.searchesFromJson(MusicStore.searchesToJson(searches)))
        assertEquals(emptyList<String>(), MusicStore.searchesFromJson("non json"))
        assertEquals(emptyList<String>(), MusicStore.searchesFromJson(null))

        val recents = listOf(MusicRecent("Canzone", "Artista", "https://music.youtube.com/watch?v=abcdefghijk", "https://x/a.jpg", 7))
        assertEquals(recents, MusicStore.recentsFromJson(MusicStore.recentsToJson(recents)))
        assertTrue(MusicStore.recentsFromJson("""[{"title":"X","url":"https://example.com"}]""").isEmpty())

        val pins = listOf(MusicPin("Playlist", "https://music.youtube.com/playlist?list=PL9", null))
        assertEquals(pins, MusicStore.pinsFromJson(MusicStore.pinsToJson(pins)))

        val resume = MusicResume("https://music.youtube.com/watch?v=abcdefghijk", "Canzone", "Artista", null, 61_000, 200_000, 99)
        assertEquals(resume, MusicStore.resumeFromJson(MusicStore.resumeToJson(resume)))
        assertNull(MusicStore.resumeFromJson("""{"url":"https://accounts.google.com/signin"}"""))
        assertNull(MusicStore.resumeFromJson(null))

        val stats = AdStats(12, 345, "pulsante-salta", 1234)
        assertEquals(stats, MusicStore.adStatsFromJson(MusicStore.adStatsToJson(stats)))
        assertEquals(AdStats(), MusicStore.adStatsFromJson("rotto"))
    }

    @Test fun adDiagnosticsMessages() {
        val e = MusicWeb.parseAd("""{"t":"ad","saved":27,"dur":30,"signal":"classe-lettore"}""")!!
        assertEquals(27L, e.savedSec); assertEquals(30L, e.durationSec); assertEquals("classe-lettore", e.signal)
        assertEquals(0L, MusicWeb.parseAd("""{"t":"ad","saved":-5}""")!!.savedSec)
        assertNull(MusicWeb.parseAd("""{"t":"state"}"""))
        assertNull(MusicWeb.parseAd("non json"))
        assertNull(MusicWeb.parseState("""{"t":"ad","saved":3}"""))
    }

    @Test fun webStateWithControls() {
        val s = MusicWeb.parseState(
            """{"t":"state","playing":true,"title":"Canzone","artist":"Artista","pos":1000,"dur":200000,""" +
                """"url":"https://music.youtube.com/watch?v=abcdefghijk","vid":"abcdefghijk","liked":true,"shuffle":false,"repeat":"one"}"""
        )!!
        assertEquals("abcdefghijk", s.videoId)
        assertEquals(true, s.liked); assertEquals(false, s.shuffle); assertEquals("one", s.repeat)
        val unknown = MusicWeb.parseState("""{"t":"state","title":"X","liked":null,"repeat":""}""")!!
        assertNull(unknown.liked); assertNull(unknown.shuffle); assertNull(unknown.repeat)
    }

    @Test fun musicCommands() {
        assertEquals("window.__asCmd && window.__asCmd('like', 0);", MusicWeb.command("like"))
        assertEquals("window.__asCmd && window.__asCmd('shuffle', 0);", MusicWeb.command("shuffle"))
        assertEquals("window.__asCmd && window.__asCmd('repeat', 0);", MusicWeb.command("repeat"))
        assertEquals("window.__asCmd && window.__asCmd('queue', 0);", MusicWeb.command("queue"))
        assertEquals("window.__asCmd && window.__asCmd('duck', 1);", MusicWeb.command("duck", 1))
        assertEquals("window.__asCmd && window.__asCmd('volume', 40);", MusicWeb.command("volume", 40))
    }
}
