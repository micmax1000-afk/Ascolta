package com.micmax.ascolta

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.net.URI
import java.net.URLEncoder

/** Un brano/playlist fissato in «Per te». */
data class MusicPin(val title: String = "", val url: String = "", val art: String? = null)

/** Un brano ascoltato di recente (cronologia locale, riavviabile con un tocco). */
data class MusicRecent(val title: String = "", val artist: String = "", val url: String = "", val art: String? = null, val at: Long = 0L)

/** Dove eri rimasto con la musica: pagina, brano e posizione, per riprendere dopo il riavvio. */
data class MusicResume(
    val url: String = "", val title: String = "", val artist: String = "", val art: String? = null,
    val posMs: Long = 0L, val durMs: Long = 0L, val at: Long = 0L
)

/** Diagnostica del salto pubblicità: quante ne ha saltate, tempo risparmiato stimato, ultimo segnale utile. */
data class AdStats(val count: Int = 0, val savedSec: Long = 0L, val lastSignal: String = "", val lastAt: Long = 0L)

/** Un annuncio saltato, riferito dallo script nella pagina (messaggio bridge «ad»). */
data class AdEvent(val savedSec: Long = 0L, val signal: String = "", val durationSec: Long = 0L)

/** Gli indirizzi di YouTube Music: scorciatoie, ricerca, radio e normalizzazione dei link ricevuti. */
object MusicLinks {
    const val BASE = "https://music.youtube.com"

    /** Le scorciatoie native sopra la pagina: etichetta → indirizzo. */
    val SHORTCUTS: List<Pair<String, String>> = listOf(
        "📚 Libreria" to "$BASE/library",
        "🎶 Playlist" to "$BASE/library/playlists",
        "❤️ Piaciuti" to "$BASE/playlist?list=LM",
        "🕘 Cronologia" to "$BASE/history",
        "🧭 Esplora" to "$BASE/explore"
    )

    fun searchUrl(query: String): String =
        "$BASE/search?q=" + URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")

    /** La radio che parte da un brano (playlist RDAMVM generata da YouTube Music). */
    fun radioUrl(videoId: String): String? =
        videoId.takeIf { it.matches(Regex("[\\w-]{11}")) }?.let { "$BASE/watch?v=$it&list=RDAMVM$it" }

    fun videoIdOf(url: String?): String? =
        url?.let { Regex("[?&]v=([\\w-]{11})").find(it)?.groupValues?.get(1) }

    /**
     * Rende apribile in Ascolta un link ricevuto da fuori: music.youtube.com così com'è,
     * un watch di youtube.com / youtu.be convertito in YouTube Music. Null per tutto il resto.
     */
    fun normalize(url: String?): String? {
        val u = runCatching { URI(url?.trim() ?: return null) }.getOrNull() ?: return null
        if (u.scheme != "https" && u.scheme != "http") return null
        val host = u.host?.lowercase() ?: return null
        val path = u.path.orEmpty()
        return when {
            host == "music.youtube.com" -> "https://music.youtube.com" + path.ifBlank { "/" } + (u.rawQuery?.let { "?$it" } ?: "")
            host in setOf("www.youtube.com", "m.youtube.com", "youtube.com") && path == "/watch" ->
                videoIdOf(url)?.let { "$BASE/watch?v=$it" + playlistSuffix(u.rawQuery) }
            host == "youtu.be" -> path.trim('/').takeIf { it.matches(Regex("[\\w-]{11}")) }?.let { "$BASE/watch?v=$it" }
            else -> null
        }
    }

    private fun playlistSuffix(rawQuery: String?): String {
        val list = rawQuery?.split('&')?.firstOrNull { it.startsWith("list=") }?.removePrefix("list=")
        return if (!list.isNullOrBlank() && list.matches(Regex("[\\w-]+"))) "&list=$list" else ""
    }

    /** Una pagina che si può salvare e riaprire: mai accesso/consenso, mai fuori da YouTube Music. */
    fun isRestorable(url: String?): Boolean {
        val n = normalize(url) ?: return false
        val path = runCatching { URI(n).path.orEmpty() }.getOrDefault("")
        return !path.startsWith("/signin") && !path.startsWith("/consent") && !path.startsWith("/account")
    }

    /** Titolo leggibile per un fissato quando la pagina non riferisce un brano. */
    fun labelFor(url: String): String = when {
        url.contains("/library/playlists") -> "Le mie playlist"
        url.contains("list=LM") -> "Brani piaciuti"
        url.contains("/library") -> "Libreria"
        url.contains("/history") -> "Cronologia"
        url.contains("/explore") -> "Esplora"
        url.contains("/search") -> "Ricerca"
        url.contains("/playlist") -> "Playlist"
        url.contains("/browse/") -> "Artista o album"
        url.contains("/watch") -> "Brano"
        else -> "YouTube Music"
    }
}

/** Le regole pure delle liste locali (dedup e limiti), separate per poterle provare nei test. */
object MusicHistory {
    const val MAX_SEARCHES = 12
    const val MAX_RECENTS = 20
    const val MAX_PINS = 12

    fun addSearch(list: List<String>, query: String): List<String> {
        val q = query.trim().replace(Regex("\\s+"), " ")
        if (q.isBlank()) return list
        return (listOf(q) + list.filter { !it.equals(q, ignoreCase = true) }).take(MAX_SEARCHES)
    }

    fun addRecent(list: List<MusicRecent>, item: MusicRecent): List<MusicRecent> {
        if (item.title.isBlank() || !MusicLinks.isRestorable(item.url)) return list
        val key = MusicLinks.videoIdOf(item.url) ?: item.url
        return (listOf(item) + list.filter { (MusicLinks.videoIdOf(it.url) ?: it.url) != key }).take(MAX_RECENTS)
    }

    fun addPin(list: List<MusicPin>, pin: MusicPin): List<MusicPin> {
        if (!MusicLinks.isRestorable(pin.url)) return list
        return (listOf(pin.copy(title = pin.title.ifBlank { MusicLinks.labelFor(pin.url) })) +
            list.filter { it.url != pin.url }).take(MAX_PINS)
    }
}

/** I dati locali della musica (ricerche, recenti, fissati, ripresa, statistiche annunci) nelle preferenze. */
object MusicStore {
    private fun prefs(c: Context) = c.getSharedPreferences("ascolta", Context.MODE_PRIVATE)
    private val gson = Gson()

    // --- serializzazione (pura, provata nei test) ---
    fun searchesToJson(list: List<String>): String = gson.toJson(list)
    fun searchesFromJson(json: String?): List<String> = runCatching {
        gson.fromJson<List<String>>(json, object : TypeToken<List<String>>() {}.type)
    }.getOrNull().orEmpty().filter { !it.isNullOrBlank() }

    fun recentsToJson(list: List<MusicRecent>): String = gson.toJson(list)
    fun recentsFromJson(json: String?): List<MusicRecent> = runCatching {
        gson.fromJson<List<MusicRecent>>(json, object : TypeToken<List<MusicRecent>>() {}.type)
    }.getOrNull().orEmpty().filterNotNull().filter { it.title.isNotBlank() && MusicLinks.isRestorable(it.url) }

    fun pinsToJson(list: List<MusicPin>): String = gson.toJson(list)
    fun pinsFromJson(json: String?): List<MusicPin> = runCatching {
        gson.fromJson<List<MusicPin>>(json, object : TypeToken<List<MusicPin>>() {}.type)
    }.getOrNull().orEmpty().filterNotNull().filter { MusicLinks.isRestorable(it.url) }
        .map { it.copy(title = it.title.ifBlank { MusicLinks.labelFor(it.url) }) }

    fun resumeToJson(r: MusicResume): String = gson.toJson(r)
    fun resumeFromJson(json: String?): MusicResume? = runCatching {
        gson.fromJson(json, MusicResume::class.java)
    }.getOrNull()?.takeIf { MusicLinks.isRestorable(it.url) }

    fun adStatsToJson(s: AdStats): String = gson.toJson(s)
    fun adStatsFromJson(json: String?): AdStats = runCatching {
        gson.fromJson(json, AdStats::class.java)
    }.getOrNull() ?: AdStats()

    // --- ricerche ---
    fun searches(c: Context): List<String> = searchesFromJson(prefs(c).getString("music_searches", null))
    fun addSearch(c: Context, query: String) {
        prefs(c).edit().putString("music_searches", searchesToJson(MusicHistory.addSearch(searches(c), query))).apply()
    }
    fun removeSearch(c: Context, query: String) {
        prefs(c).edit().putString("music_searches", searchesToJson(searches(c).filter { it != query })).apply()
    }
    fun clearSearches(c: Context) { prefs(c).edit().remove("music_searches").apply() }

    // --- brani recenti ---
    fun recents(c: Context): List<MusicRecent> = recentsFromJson(prefs(c).getString("music_recents", null))
    fun addRecent(c: Context, item: MusicRecent) {
        val old = recents(c)
        val new = MusicHistory.addRecent(old, item)
        // la pagina riferisce lo stato ogni mezzo secondo: si scrive solo se cambia davvero qualcosa
        if (new != old) prefs(c).edit().putString("music_recents", recentsToJson(new)).apply()
    }

    // --- fissati in «Per te» ---
    fun pins(c: Context): List<MusicPin> = pinsFromJson(prefs(c).getString("music_pins", null))
    fun addPin(c: Context, pin: MusicPin): Boolean {
        val new = MusicHistory.addPin(pins(c), pin)
        if (new.isEmpty()) return false
        prefs(c).edit().putString("music_pins", pinsToJson(new)).apply()
        return true
    }
    fun removePin(c: Context, url: String) {
        prefs(c).edit().putString("music_pins", pinsToJson(pins(c).filter { it.url != url })).apply()
    }

    // --- ripresa ---
    fun resume(c: Context): MusicResume? = resumeFromJson(prefs(c).getString("music_resume", null))
    fun saveResume(c: Context, r: MusicResume) {
        if (!MusicLinks.isRestorable(r.url)) return
        prefs(c).edit().putString("music_resume", resumeToJson(r)).apply()
    }

    // --- diagnostica annunci ---
    fun adStats(c: Context): AdStats = adStatsFromJson(prefs(c).getString("music_ad_stats", null))
    fun addAd(c: Context, e: AdEvent): AdStats {
        val s = adStats(c)
        val new = AdStats(s.count + 1, s.savedSec + e.savedSec.coerceAtLeast(0), e.signal, System.currentTimeMillis())
        prefs(c).edit().putString("music_ad_stats", adStatsToJson(new)).apply()
        return new
    }
    fun clearAdStats(c: Context) { prefs(c).edit().remove("music_ad_stats").apply() }
}
