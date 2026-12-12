package com.micmax.ascolta

import java.text.Normalizer
import java.util.Base64
import java.util.Locale

/**
 * Identificatori dell'albero di contenuti mostrato da Android Auto.
 * La parte «pura» (niente Android) sta qui così si può provare con i test.
 */
object CarIds {
    const val ROOT = "root"
    const val CONTINUA = "continua"
    const val CODA = "coda"
    const val PODCAST = "podcast"
    const val RADIO_PREFERITE = "radio-preferite"
    const val RADIO_TOP = "radio-top"

    private const val FEED_PREFIX = "feed:"

    /** L'URL del feed dentro l'id, codificato così non contiene caratteri strani. */
    fun feed(feedUrl: String): String =
        FEED_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(feedUrl.toByteArray(Charsets.UTF_8))

    fun feedUrl(id: String): String? {
        if (!id.startsWith(FEED_PREFIX)) return null
        return runCatching {
            String(Base64.getUrlDecoder().decode(id.removePrefix(FEED_PREFIX)), Charsets.UTF_8)
        }.getOrNull()?.takeIf { it.startsWith("http") }
    }

    fun isCategory(id: String): Boolean =
        id in setOf(ROOT, CONTINUA, CODA, PODCAST, RADIO_PREFERITE, RADIO_TOP) || feedUrl(id) != null
}

/** Ricerca a voce / testuale in auto: confronto senza accenti né maiuscole. */
object CarSearch {
    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.ITALIAN), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Tutte le parole cercate devono comparire in almeno uno dei campi. */
    fun matches(query: String, vararg fields: String?): Boolean {
        val words = normalize(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return false
        val haystack = normalize(fields.filterNotNull().joinToString(" "))
        return words.all { it in haystack }
    }

    /** Più alto = più pertinente: nome uguale, poi inizio uguale, poi contenuto. */
    fun score(query: String, title: String): Int {
        val q = normalize(query)
        val t = normalize(title)
        return when {
            q.isEmpty() || t.isEmpty() -> 0
            t == q -> 100
            t.startsWith(q) -> 80
            q.split(' ').all { it in t } -> 60
            else -> 0
        }
    }
}
