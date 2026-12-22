package com.micmax.ascolta

import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// refresh delle schede (si impostano quando la scheda viene costruita)
var refreshHome: (() -> Unit)? = null
var refreshMusic: (() -> Unit)? = null
var refreshPodcasts: (() -> Unit)? = null
var refreshRadio: (() -> Unit)? = null

private fun MainActivity.tabScroll(build: (LinearLayout) -> Unit): Pair<View, LinearLayout> {
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(16)) }
    root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
    build(body)
    return root to body
}

private fun MainActivity.tabHeader(title: String, vararg actions: Triple<String, String, () -> Unit>): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(8), dp(4))
    addView(TextView(this@tabHeader).apply { text = title; textSize = 22f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)) }, LinearLayout.LayoutParams(0, -2, 1f))
    actions.forEach { (t, label, f) -> addView(TextView(this@tabHeader).apply { text = t; textSize = 22f; gravity = Gravity.CENTER; contentDescription = label; setOnClickListener { f() } }, LinearLayout.LayoutParams(dp(48), dp(48))) }
}

private fun minutesLeft(c: android.content.Context, e: Episode): String {
    val pos = AudioStore.position(c, e.id); val dur = e.durationSec * 1000
    return if (dur > 0 && pos > 0 && !AudioStore.isFinished(c, e.id)) "${((dur - pos) / 60000).coerceAtLeast(1)} min rimasti" else if (dur > 0) "${(dur / 60000).coerceAtLeast(1)} min" else ""
}

private val DAY = SimpleDateFormat("d MMM", Locale.ITALIAN)

fun episodeSub(c: android.content.Context, e: Episode) = listOf(e.podcastTitle, if (e.time > 0) DAY.format(Date(e.time)) else "", minutesLeft(c, e)).filter { it.isNotBlank() }.joinToString(" · ")

/** Tessera editoriale compatta per la nuova home: icona grande, titolo e descrizione. */
private fun MainActivity.editorialTile(parent: LinearLayout, emoji: String, title: String, subtitle: String, tint: Int, onClick: () -> Unit) {
    val tile = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.START
        background = roundBg(tint, 22)
        setPadding(dp(16), dp(15), dp(12), dp(14))
        minimumHeight = dp(132)
        isClickable = true; isFocusable = true; setOnClickListener { onClick() }
    }
    tile.addView(TextView(this).apply { text = emoji; textSize = 30f; setPadding(0, 0, 0, dp(9)) })
    tile.addView(TextView(this).apply { text = title; textSize = 17f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(android.graphics.Color.WHITE) })
    tile.addView(TextView(this).apply { text = subtitle; textSize = 12f; setTextColor(0xFFE5ECFF.toInt()); setPadding(0, dp(3), 0, 0) })
    parent.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
}

// ======================= Per te =======================

/** Un grande riquadro bianco: icona a sinistra, titolo, riga piccola, freccia. */
private fun MainActivity.bigCard(parent: LinearLayout, emoji: String, title: String, sub: String, onClick: () -> Unit) {
    val r = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = roundBg(col(R.color.card), 26, col(R.color.stroke)); setPadding(dp(20), dp(18), dp(20), dp(18))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }; isClickable = true; setOnClickListener { onClick() }
    }
    r.addView(TextView(this).apply { text = emoji; textSize = 36f; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(64), -2))
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    col.addView(TextView(this).apply { text = title; textSize = 21f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)) })
    col.addView(TextView(this).apply { text = sub; textSize = 14.5f; setTextColor(col(R.color.muted)) })
    r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
    r.addView(TextView(this).apply { text = "›"; textSize = 28f; setTextColor(col(R.color.muted)) })
    parent.addView(r)
}

fun MainActivity.buildHomeTab(): View {
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
    root.addView(tabHeader("Ascolta", Triple("⏰", "Sveglia con la radio") { openRadioAlarm() }, Triple("⚙️", "Impostazioni") { openSettings() }))
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(6), dp(14), dp(16)) }
    root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
    fun render() {
        body.removeAllViews()
        val recent = AudioStore.recent(this).take(4)
        val last = lastStation()
        val q = AudioQueue.list(this)
        val resume = MusicStore.resume(this)
        val pins = MusicStore.pins(this)
        val musicRecents = MusicStore.recents(this).take(4)
        val hasHistory = recent.isNotEmpty() || last != null || q.isNotEmpty() || resume != null || pins.isNotEmpty() || musicRecents.isNotEmpty()

        // Dashboard editoriale: hero compatto e accesso alle aree come tessere, non come menu in elenco.
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF254F9B.toInt(), 0xFF10264D.toInt())
            ).apply { cornerRadius = dp(26).toFloat() }
            setPadding(dp(20), dp(20), dp(20), dp(20))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        }
        hero.addView(TextView(this).apply { text = "IL TUO AUDIO, SENZA INTERRUZIONI"; textSize = 10.5f; letterSpacing = .13f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(0xFFBFD2FF.toInt()) })
        hero.addView(TextView(this).apply { text = if (hasHistory) "Bentornato all'ascolto." else "Cosa vuoi ascoltare?"; textSize = 25f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(-1); setPadding(0, dp(6), 0, dp(4)) })
        hero.addView(TextView(this).apply { text = "Podcast, radio in diretta e YouTube Music."; textSize = 13f; setTextColor(0xFFE0E9FF.toInt()) })
        body.addView(hero)

        val destinations = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        editorialTile(destinations, "🎙️", "Podcast", "Storie e puntate", 0xFF345A83.toInt()) { showTab(2) }
        editorialTile(destinations, "📻", "Radio", "In diretta", 0xFF315F67.toInt()) { showTab(3) }
        body.addView(destinations)
        val musicTile = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = roundBg(0xFF252F45.toInt(), 20)
            setPadding(dp(17), dp(13), dp(17), dp(13))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(4), dp(3), dp(4), dp(10)) }
            isClickable = true; isFocusable = true; setOnClickListener { showTab(1) }
            addView(TextView(this@buildHomeTab).apply { text = "🎵"; textSize = 27f; setPadding(0, 0, dp(13), 0) })
            addView(LinearLayout(this@buildHomeTab).apply { orientation = LinearLayout.VERTICAL
                addView(TextView(this@buildHomeTab).apply { text = "YouTube Music"; textSize = 16f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(-1) })
                addView(TextView(this@buildHomeTab).apply { text = "Apri la tua musica"; textSize = 12f; setTextColor(0xFFB9C5DC.toInt()) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@buildHomeTab).apply { text = "↗"; textSize = 22f; setTextColor(-1) })
        }
        body.addView(musicTile)

        if (hasHistory) {
            sectionLabel(body, "RIPRENDI DA DOVE ERI")
            resume?.let { r ->
                val pos = if (r.posMs > 30_000 && r.durMs > 0) " · eri a ${clockText(r.posMs)}" else ""
                listRow(body, "🎵", "Riprendi la musica", listOf(r.title.ifBlank { MusicLinks.labelFor(r.url) }, r.artist).filter { it.isNotBlank() }.joinToString(" · ") + pos, image = r.art) { openMusicUrl(r.url) }
            }
            recent.forEach { e -> listRow(body, "🎙", e.title, episodeSub(this, e), { episodeMenu(e) }, { episodeMenu(e) }, image = e.artwork, actionIcon = "⋮", actionLabel = "Altre azioni") { playEpisode(e) } }
            last?.let { st -> listRow(body, "📻", st.name, "Ultima radio ascoltata", image = st.favicon) { playStation(st) } }
            if (q.isNotEmpty()) listRow(body, "📋", "La tua coda · ${q.size}", "Prossimi contenuti in ascolto") { openQueue() }
        }
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(col(R.color.accent), 24)
            setPadding(dp(20), dp(18), dp(20), dp(18))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
            addView(TextView(this@buildHomeTab).apply {
                text = "IL TUO SPAZIO AUDIO"
                textSize = 11f
                letterSpacing = 0.12f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(0xFFDCE6FF.toInt())
            })
            addView(TextView(this@buildHomeTab).apply {
                text = "Ascolta quello che ami."
                textSize = 23f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(android.graphics.Color.WHITE)
                setPadding(0, dp(5), 0, dp(3))
            })
            addView(TextView(this@buildHomeTab).apply {
                text = "Musica, podcast e radio. Tutto in un unico posto."
                textSize = 13.5f
                setTextColor(0xFFE7EDFF.toInt())
            })
        })

        // la prima volta: i tre riquadri grandi spiegano cosa c'è; dopo, quello che stavi ascoltando sta in cima
        if (!hasHistory) {
            bigCard(body, "🎙️", "Podcast", "Cerca e segui i tuoi podcast") { showTab(2) }
            bigCard(body, "📻", "Radio", "Le radio italiane in diretta") { showTab(3) }
            bigCard(body, "🎵", "Musica", "YouTube Music, qui dentro") { showTab(1) }
        } else {
            sectionLabel(body, "CONTINUA")
            resume?.let { r ->
                val pos = if (r.posMs > 30_000 && r.durMs > 0) " · eri a ${clockText(r.posMs)}" else ""
                listRow(body, "🎵", "Riprendi la musica", listOf(r.title.ifBlank { MusicLinks.labelFor(r.url) }, r.artist).filter { it.isNotBlank() }.joinToString(" · ") + pos, image = r.art) { openMusicUrl(r.url) }
            }
            recent.forEach { e -> listRow(body, "🎙", e.title, episodeSub(this, e), { episodeMenu(e) }, { episodeMenu(e) }, image = e.artwork, actionIcon = "⋮", actionLabel = "Altre azioni") { playEpisode(e) } }
            last?.let { s -> listRow(body, "📻", s.name, "Ultima radio ascoltata", image = s.favicon) { playStation(s) } }
            if (q.isNotEmpty()) listRow(body, "📋", "Coda · ${q.size}", "Si ascoltano una dopo l'altra") { openQueue() }
            body.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, dp(4))
                listOf(Triple("🎙️", "Podcast", 2), Triple("📻", "Radio", 3), Triple("🎵", "Musica", 1)).forEach { (em, t, i) ->
                    addView(bigButton(em, t, false) { showTab(i) }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
                }
            })
        }
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = roundBg(col(R.color.card), 26, col(R.color.stroke)); setPadding(dp(20), dp(16), dp(20), dp(16))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }; isClickable = true; setOnClickListener { openPodcastSearch() }
            addView(TextView(this@buildHomeTab).apply { text = "🔎  Cerca un podcast"; textSize = 17f; setTextColor(col(R.color.muted)) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(TextView(this@buildHomeTab).apply { text = "›"; textSize = 24f; setTextColor(col(R.color.muted)) })
        })
        if (pins.isNotEmpty()) {
            sectionLabel(body, "MUSICA FISSATA")
            pins.forEach { pin ->
                listRow(body, "📌", pin.title, MusicLinks.labelFor(pin.url), { MusicStore.removePin(this, pin.url); toast("Tolto dai fissati"); render() },
                    { MusicStore.removePin(this, pin.url); toast("Tolto dai fissati"); render() }, image = pin.art, actionIcon = "✕", actionLabel = "Togli dai fissati") { openMusicUrl(pin.url) }
            }
        }
        if (musicRecents.isNotEmpty()) {
            sectionLabel(body, "MUSICA RECENTE")
            musicRecents.forEach { r -> listRow(body, "🎵", r.title, r.artist.ifBlank { null }, image = r.art) { openMusicUrl(r.url) } }
        }
        val eps = repo.cachedEpisodes().filter { !AudioStore.isFinished(this, it.id) }.take(8)
        if (eps.isNotEmpty()) {
            sectionLabel(body, "NUOVE PUNTATE")
            eps.forEach { e -> listRow(body, "🎙", e.title, episodeSub(this, e), { episodeMenu(e) }, { episodeMenu(e) }, image = e.artwork, actionIcon = "⋮", actionLabel = "Altre azioni") { playEpisode(e) } }
        }
        if (repo.subscriptions().isNotEmpty()) listRow(body, "🔄", "Aggiorna le puntate", "Cerca le novità dei podcast che segui") {
            toast("Cerco le novità…"); io.execute { repo.refreshEpisodes(); runOnUiThread { render() } }
        }
        val favs = repo.favoriteStations()
        if (favs.isNotEmpty()) {
            sectionLabel(body, "RADIO PREFERITE")
            body.addView(chipBar(favs.take(12).map { s -> "📻 ${s.name.take(22)}" to { playStation(s) } }))
        }
    }
    refreshHome = { render() }
    render()
    if (repo.subscriptions().isNotEmpty() && repo.cachedEpisodes().isEmpty()) io.execute { repo.refreshEpisodes(); runOnUiThread { render() } }
    return root
}

internal fun MainActivity.lastStation(): RadioStation? = runCatching {
    com.google.gson.Gson().fromJson(getSharedPreferences("ascolta", android.content.Context.MODE_PRIVATE).getString("last_station", null), RadioStation::class.java)
}.getOrNull()

/** Menu di una puntata: ascolta dopo, scarica, segna come ascoltata. */
fun MainActivity.episodeMenu(e: Episode) {
    val downloaded = repo.isDownloaded(e)
    val opts = arrayOf("▶ Ascolta ora", "📋 Ascolta dopo", if (downloaded) "🗑 Togli il file scaricato" else "⬇ Scarica", "✓ Segna come ascoltata")
    MaterialAlertDialogBuilder(this).setTitle(e.title.take(60)).setItems(opts) { _, w ->
        when (w) {
            0 -> playEpisode(e)
            1 -> { AudioQueue.add(this, e); toast("Aggiunta alla coda"); refreshTop() }
            2 -> if (downloaded) { repo.localFile(e).delete(); toast("File tolto"); refreshTop() } else { toast(if (PodcastAuto.download(this, e)) "Scarico…" else "Non riesco a scaricare") }
            3 -> { AudioStore.markFinished(this, e.id); refreshTop(); refreshHome?.invoke() }
        }
    }.show()
}

// ======================= Musica =======================

fun MainActivity.buildMusicTab(): View {
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
    val w = musicWebView()
    (w.parent as? android.view.ViewGroup)?.removeView(w)

    // ricerca nativa: campo, dettatura vocale e tasto Cerca
    val searchField = field("Cerca musica, artisti, album…", null).apply {
        setSingleLine(); imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        setOnEditorActionListener { _, _, _ -> searchMusic(text.toString()); true }
    }
    val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(1), dp(10), dp(1)) }
    searchField.setPadding(dp(12), dp(5), dp(12), dp(5))
    searchField.minHeight = dp(46)
    searchRow.addView(searchField, LinearLayout.LayoutParams(0, dp(48), 1f))
    searchRow.addView(TextView(this).apply {
        text = "🎤"; textSize = 21f; gravity = Gravity.CENTER; contentDescription = "Cerca con la voce"
        setOnClickListener { startVoiceSearch() }
    }, LinearLayout.LayoutParams(dp(44), dp(44)))
    searchRow.addView(MaterialButton(this).apply {
        text = "Cerca"; isAllCaps = false
        setOnClickListener { searchMusic(searchField.text.toString()) }
    }, LinearLayout.LayoutParams(-2, dp(44)))
    root.addView(searchRow, LinearLayout.LayoutParams(-1, dp(50)))

    // cronologia locale delle ricerche (tocca per cercare di nuovo, ✕ per svuotarla)
    val historyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    root.addView(historyBox)
    var lastHistoryKey: String? = null
    fun renderHistory() {
        val searches = MusicStore.searches(this)
        val key = searches.joinToString("|")
        if (key == lastHistoryKey) return
        lastHistoryKey = key
        historyBox.removeAllViews()
        if (searches.isNotEmpty()) historyBox.addView(chipBar(
            searches.take(8).map { q -> "🕘 $q" to { searchField.setText(q); searchMusic(q) } } +
                listOf("✕ Svuota" to { MusicStore.clearSearches(this); renderHistory() })
        ))
    }

    // scorciatoie native e comandi della pagina
    root.addView(chipBar(
        MusicLinks.SHORTCUTS.map { (label, url) -> label to { openMusicUrl(url) } } + listOf(
            "‹ Indietro" to { if (w.canGoBack()) w.goBack() },
            "🏠 Inizio" to { openMusicUrl(YT_MUSIC_HOME) },
            "⟳ Ricarica" to { musicErrorUrl = null; w.reload() },
            "📌 Fissa in Per te" to { pinCurrentMusic() },
            "⛶ Lettore" to { if (nowInfo() != null) openPlayer() else toast("Fai partire prima una canzone") }
        )
    ))

    // barra di caricamento sottile
    val progress = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 100; progress = 100; visibility = View.GONE
        progressTintList = android.content.res.ColorStateList.valueOf(col(R.color.accent))
    }
    root.addView(progress, LinearLayout.LayoutParams(-1, dp(3)))

    // la pagina, con sopra l'errore nativo se non si carica (niente pagina bianca)
    val frame = FrameLayout(this)
    frame.addView(w, FrameLayout.LayoutParams(-1, -1))
    val errorBox = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(col(R.color.bg))
        setPadding(dp(28), dp(28), dp(28), dp(28)); visibility = View.GONE; isClickable = true
        addView(TextView(this@buildMusicTab).apply { text = "📡"; textSize = 44f; gravity = Gravity.CENTER })
        addView(TextView(this@buildMusicTab).apply {
            text = "Non riesco a caricare YouTube Music"; textSize = 18f; gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)); setPadding(0, dp(10), 0, dp(6))
        })
        addView(TextView(this@buildMusicTab).apply {
            text = "Controlla la connessione e riprova."; textSize = 14.5f; gravity = Gravity.CENTER; setTextColor(col(R.color.muted))
        })
        addView(primaryButton("⟳ Riprova") { musicErrorUrl = null; w.reload() })
        addView(primaryButton("🏠 Torna all'inizio") { musicErrorUrl = null; openMusicUrl(YT_MUSIC_HOME) })
    }
    frame.addView(errorBox, FrameLayout.LayoutParams(-1, -1))
    root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))

    // diagnostica discreta del salto pubblicità
    val diag = TextView(this).apply {
        textSize = 12f; setTextColor(col(R.color.muted)); gravity = Gravity.CENTER; setPadding(dp(10), dp(5), dp(10), dp(7))
        setOnClickListener {
            val st = MusicStore.adStats(this@buildMusicTab)
            MaterialAlertDialogBuilder(this@buildMusicTab).setTitle("Pubblicità saltate")
                .setMessage("Saltate finora: ${st.count}\nTempo risparmiato stimato: ${clockText(st.savedSec * 1000)}\nUltimo segnale utile: ${st.lastSignal.ifBlank { "—" }}")
                .setPositiveButton("Chiudi", null)
                .setNeutralButton("Azzera") { _, _ -> MusicStore.clearAdStats(this@buildMusicTab); refreshMusic?.invoke() }
                .show()
        }
    }
    root.addView(diag)

    fun render() {
        progress.progress = musicProgress
        progress.visibility = if (musicProgress in 1..99) View.VISIBLE else View.GONE
        errorBox.visibility = if (musicErrorUrl != null) View.VISIBLE else View.GONE
        val st = MusicStore.adStats(this)
        diag.text = if (st.count > 0) "📺 Pubblicità saltate: ${st.count} · circa ${clockText(st.savedSec * 1000)} risparmiati" else "📺 Le pubblicità vengono saltate da sole"
        renderHistory()
    }
    refreshMusic = { render() }
    render()
    return root
}

// ======================= Podcast =======================

fun MainActivity.buildPodcastTab(): View {
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
    root.addView(tabHeader("Podcast", Triple("🔍", "Cerca un podcast") { openPodcastSearch() }))
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(16)) }
    root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
    fun render() {
        body.removeAllViews()
        val q = AudioQueue.list(this)
        val subs = repo.subscriptions()
        featureBanner(body, "Il tuo ascolto", "I tuoi podcast", if (subs.isEmpty()) "Scopri nuove voci e segui i programmi che ami." else "${subs.size} programmi seguiti · nuove puntate a portata di mano", "🎙️")
        if (q.isNotEmpty()) listRow(body, "📋", "Coda · ${q.size}", "Si ascoltano una dopo l'altra") { openQueue() }
        if (subs.isEmpty()) {
            hintLabel(body, "Non segui ancora nessun podcast.")
            listRow(body, "🔍", "Cerca un podcast", "Per nome o argomento") { openPodcastSearch() }
            listRow(body, "📥", "Importa da un file OPML", "Il file con l'elenco dei tuoi podcast (anche da Web Launcher)") { importOpml() }
            categoryGrid(body)
            return
        }
        sectionLabel(body, "LA TUA LIBRERIA · ${subs.size}")
        val shelf = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(2), dp(2), dp(2), dp(8)) }
        subs.sortedBy { it.title.lowercase() }.forEach { p ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(dp(132), -2).apply { marginEnd = dp(10) }
                isClickable = true; isFocusable = true; setOnClickListener { openPodcast(p) }
                val cover = FrameLayout(this@buildPodcastTab).apply {
                    background = roundBg(col(R.color.icbg), 18); clipToOutline = true
                    addView(TextView(this@buildPodcastTab).apply { text = "🎙"; textSize = 34f; gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
                    p.artwork?.let { url -> addView(android.widget.ImageView(this@buildPodcastTab).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; Img.load(url, this) }, FrameLayout.LayoutParams(-1, -1)) }
                }
                addView(cover, LinearLayout.LayoutParams(-1, dp(132)))
                addView(TextView(this@buildPodcastTab).apply { text = p.title; textSize = 13.5f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)); maxLines = 2; setPadding(dp(2), dp(7), dp(2), 0) })
                addView(TextView(this@buildPodcastTab).apply { text = p.author.ifBlank { "Podcast seguito" }; textSize = 11.5f; setTextColor(col(R.color.muted)); maxLines = 1; setPadding(dp(2), dp(2), dp(2), 0) })
            }
            shelf.addView(card)
        }
        body.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(shelf) })
        listRow(body, "＋", "Trova altri podcast", "Esplora per argomento o nome") { openPodcastSearch() }
        categoryGrid(body)
    }
    refreshPodcasts = { render() }
    render()
    return root
}

/** Le categorie dei podcast, due per riga. */
private fun MainActivity.categoryGrid(body: LinearLayout) {
    sectionLabel(body, "CATEGORIE")
    val grid = android.widget.GridLayout(this).apply { columnCount = 2 }
    AudioRepository.CATEGORIES.forEach { (emoji, name, code) ->
        grid.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = roundBg(col(R.color.card), 18, col(R.color.stroke))
            setPadding(dp(14), dp(12), dp(10), dp(12))
            minimumHeight = dp(68)
            elevation = dp(2).toFloat()
            isClickable = true
            isFocusable = true
            addView(TextView(this@categoryGrid).apply {
                text = emoji; textSize = 22f; gravity = Gravity.CENTER
                background = roundBg(col(R.color.icbg), 12)
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) }
            })
            addView(LinearLayout(this@categoryGrid).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@categoryGrid).apply { text = name; textSize = 14.5f; setTextColor(col(R.color.text)); setTypeface(typeface, android.graphics.Typeface.BOLD); maxLines = 2 })
                addView(TextView(this@categoryGrid).apply { text = "Esplora"; textSize = 11.5f; setTextColor(col(R.color.muted)); setPadding(0, dp(2), 0, 0) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            setOnClickListener { openPodcastList("$emoji $name") { repo.topByGenre(code.first, code.second) } }
        }, android.widget.GridLayout.LayoutParams().apply { width = 0; columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f); setMargins(dp(5), dp(5), dp(5), dp(5)) })
    }
    body.addView(grid)
}

/** Un elenco di podcast caricato da internet (categoria). */
fun MainActivity.openPodcastList(title: String, load: () -> List<Podcast>) {
    openScreen(title) { body, _ ->
        hintLabel(body, "Cerco i podcast…")
        io.execute {
            val list = runCatching { load() }.getOrDefault(emptyList())
            runOnUiThread {
                body.removeAllViews()
                if (list.isEmpty()) hintLabel(body, "Non trovo podcast: controlla la connessione.")
                else hintLabel(body, "I più ascoltati in Italia. Tocca un podcast per vedere le puntate e seguirlo.")
                list.forEachIndexed { i, p -> listRow(body, "${i + 1}", p.title, p.author.ifBlank { null }, image = p.artwork) { openPodcast(p) } }
            }
        }
    }
}

fun MainActivity.openPodcast(p: Podcast) {
    openScreen(p.title.take(28)) { body, scr ->
        fun render(eps: List<Episode>?) {
            body.removeAllViews()
            val subscribed = repo.isSubscribed(p.feedUrl)
            val headRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(4), 0, dp(10)) }
            headRow.addView(FrameLayout(this).apply {
                background = roundBg(col(R.color.icbg), 18); clipToOutline = true
                addView(TextView(this@openPodcast).apply { text = "🎙"; textSize = 40f; gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
                (p.artwork ?: eps?.firstOrNull()?.artwork)?.let { u -> addView(android.widget.ImageView(this@openPodcast).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; Img.load(u, this) }, FrameLayout.LayoutParams(-1, -1)) }
            }, LinearLayout.LayoutParams(dp(110), dp(110)).apply { marginEnd = dp(14) })
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(TextView(this).apply { text = p.title; textSize = 19f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)); maxLines = 3 })
            if (p.author.isNotBlank()) info.addView(TextView(this).apply { text = p.author; textSize = 13.5f; setTextColor(col(R.color.muted)); setPadding(0, dp(2), 0, dp(8)) })
            info.addView(MaterialButton(this, null, if (subscribed) com.google.android.material.R.attr.materialButtonOutlinedStyle else com.google.android.material.R.attr.materialButtonStyle).apply {
                text = if (subscribed) "✓ Lo segui" else "＋ Segui"; isAllCaps = false
                setOnClickListener { if (subscribed) repo.unsubscribe(p.feedUrl) else repo.subscribe(p); toast(if (subscribed) "Non lo segui più" else "Lo segui"); render(eps); refreshPodcasts?.invoke() }
            })
            headRow.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            body.addView(headRow)
            val o = PodcastPrefs.get(this, p.feedUrl)
            listRow(body, "⚡", "Velocità di questo podcast", if (o.speed > 0) "${o.speed}×" else "Come la velocità generale") {
                val speeds = floatArrayOf(0f, 0.8f, 1f, 1.25f, 1.5f, 1.75f, 2f)
                MaterialAlertDialogBuilder(this).setTitle("Velocità").setItems(speeds.map { if (it == 0f) "Come la generale" else "$it×" }.toTypedArray()) { _, w -> PodcastPrefs.set(this, p.feedUrl, o.copy(speed = speeds[w])); render(eps) }.show()
            }
            if (eps == null) { hintLabel(body, "Cerco le puntate…"); return }
            if (eps.isEmpty()) { hintLabel(body, "Non riesco a leggere le puntate di questo podcast."); return }
            sectionLabel(body, "PUNTATE")
            eps.take(40).forEach { e ->
                val d = if (repo.isDownloaded(e)) "⬇ " else ""
                listRow(body, if (AudioStore.isFinished(this, e.id)) "✓" else "🎙", e.title, d + episodeSub(this, e).removePrefix(e.podcastTitle + " · "), { episodeMenu(e) }, { episodeMenu(e) }, image = e.artwork ?: p.artwork, actionIcon = "⋮", actionLabel = "Altre azioni") { playEpisode(e) }
            }
            hintLabel(body, "Tocca ⋮ su una puntata per ascoltarla dopo, scaricarla o segnarla come ascoltata.")
        }
        scr.refresh = { render(repo.cachedEpisodes().filter { it.feedUrl == p.feedUrl }.ifEmpty { null }) }
        render(null)
        io.execute { val eps = runCatching { repo.episodes(p.feedUrl) }.getOrDefault(emptyList()); runOnUiThread { render(eps) } }
    }
}

fun MainActivity.openPodcastSearch() {
    openScreen("Cerca un podcast") { body, _ ->
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun search(q: String) {
            if (q.length < 2) { toast("Scrivi almeno due lettere"); return }
            results.removeAllViews(); hintLabel(results, "Cerco…")
            io.execute {
                val list = runCatching { repo.search(q) }.getOrNull()
                runOnUiThread {
                    results.removeAllViews()
                    when {
                        list == null -> hintLabel(results, "Non riesco a cercare: controlla la connessione.")
                        list.isEmpty() -> hintLabel(results, "Nessun podcast trovato per «$q».")
                        else -> list.forEach { p -> listRow(results, "🎙", p.title, p.author.ifBlank { null }, image = p.artwork) { openPodcast(p) } }
                    }
                }
            }
        }
        searchBox(body, "Nome o argomento") { search(it) }
        body.addView(results)
    }
}

fun MainActivity.openQueue() {
    openScreen("Coda", "Svuota", { AudioQueue.clear(this); refreshTop() }) { body, scr ->
        fun render() {
            body.removeAllViews()
            val q = AudioQueue.list(this)
            if (q.isEmpty()) { hintLabel(body, "La coda è vuota. Tocca ⋮ su una puntata e scegli «Ascolta dopo»."); return }
            q.forEachIndexed { i, e ->
                listRow(body, "${i + 1}", e.title, e.podcastTitle, { MaterialAlertDialogBuilder(this).setItems(arrayOf("⬆ Sposta su", "⬇ Sposta giù")) { _, w -> AudioQueue.move(this, e.id, w == 0); render() }.show() },
                    { AudioQueue.remove(this, e.id); render() }, image = e.artwork) { AudioQueue.remove(this, e.id); playEpisode(e); render() }
            }
        }
        scr.refresh = { render() }
        render()
    }
}

// ======================= Radio =======================

fun MainActivity.buildRadioTab(): View {
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
    root.addView(tabHeader("Radio", Triple("🔍", "Cerca una radio") { openStationSearch() }))
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(16)) }
    root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
    fun render() {
        body.removeAllViews()
        val favs = repo.favoriteStations()
        val radioHero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF176B72.toInt(), 0xFF123B52.toInt())).apply { cornerRadius = dp(26).toFloat() }
            setPadding(dp(20), dp(20), dp(20), dp(20))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) }
            addView(TextView(this@buildRadioTab).apply { text = "RADIO · LIVE"; textSize = 10.5f; letterSpacing = .14f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(0xFFBDEBE7.toInt()) })
            addView(TextView(this@buildRadioTab).apply { text = "Il mondo, in diretta."; textSize = 25f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(-1); setPadding(0, dp(5), 0, dp(4)) })
            addView(TextView(this@buildRadioTab).apply { text = if (favs.isEmpty()) "Scopri nuove stazioni e crea la tua selezione." else "${favs.size} stazioni nella tua raccolta."; textSize = 13f; setTextColor(0xFFE0F4F2.toInt()) })
        }
        body.addView(radioHero)
        if (favs.isNotEmpty()) {
            sectionLabel(body, "ACCESSO RAPIDO")
            val grid = android.widget.GridLayout(this).apply { columnCount = 2 }
            favs.take(8).forEach { station ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; background = roundBg(col(R.color.card), 20, col(R.color.stroke))
                    setPadding(dp(13), dp(13), dp(11), dp(12)); minimumHeight = dp(112)
                    isClickable = true; isFocusable = true; setOnClickListener { playStation(station) }
                    val art = FrameLayout(this@buildRadioTab).apply {
                        background = roundBg(col(R.color.icbg), 14); clipToOutline = true
                        addView(TextView(this@buildRadioTab).apply { text = "📻"; textSize = 24f; gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
                        station.favicon?.let { url -> addView(android.widget.ImageView(this@buildRadioTab).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; Img.load(url, this) }, FrameLayout.LayoutParams(-1, -1)) }
                    }
                    addView(art, LinearLayout.LayoutParams(dp(48), dp(48)))
                    addView(TextView(this@buildRadioTab).apply { text = station.name; textSize = 14f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)); maxLines = 2; setPadding(0, dp(8), 0, 0) })
                    addView(TextView(this@buildRadioTab).apply { text = "●  ASCOLTA"; textSize = 10f; letterSpacing = .08f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(0xFF249A83.toInt()); setPadding(0, dp(5), 0, 0) })
                }
                grid.addView(tile, android.widget.GridLayout.LayoutParams().apply { width = 0; columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f); setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            body.addView(grid)
            if (favs.size > 8) { sectionLabel(body, "TUTTE LE PREFERITE"); favs.drop(8).forEach { station -> stationRow(body, station, station.state.ifBlank { null }, "⭐") } }
        }
        sectionLabel(body, "ESPLORA LE STAZIONI")
        val discover = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        editorialTile(discover, "🇮🇹", "Italia", "Le più ascoltate", 0xFF315F67.toInt()) { openStations("Radio in Italia") { repo.nationalStations() } }
        editorialTile(discover, "🗺️", "Regioni", "Vicino a te", 0xFF345A83.toInt()) {
            MaterialAlertDialogBuilder(this@buildRadioTab).setTitle("Regione").setItems(AudioRepository.REGIONS.map { it.first }.toTypedArray()) { _, w ->
                val region = AudioRepository.REGIONS[w]; openStations("Radio · ${region.first}") { repo.regionStations(region.second) }
            }.show()
        }
        body.addView(discover)
        listRow(body, "🔍", "Cerca una stazione", "Per nome o emittente") { openStationSearch() }
        if (favs.isEmpty()) hintLabel(body, "Quando trovi una radio che ti piace, aggiungila ai preferiti con ☆.")
    }
    refreshRadio = { render() }
    render()
    return root
}

/** Una radio nell'elenco: tocca per ascoltarla, la stellina a destra la mette (o la toglie) tra le preferite. */
private fun MainActivity.stationRow(parent: LinearLayout, s: RadioStation, sub: String?, icon: String = "📻") {
    val fav = repo.favoriteStations().any { it.id == s.id }
    var row: LinearLayout? = null
    row = listRow(parent, icon, s.name, sub, { stationMenu(s) }, {
        val on = repo.toggleFavorite(s); toast(if (on) "⭐ Tra le preferite" else "Tolta dalle preferite")
        // la stellina cambia subito anche negli elenchi che non si ridisegnano (ricerca, regioni)
        (row?.getChildAt(row!!.childCount - 1) as? TextView)?.apply { text = if (on) "★" else "☆"; contentDescription = if (on) "Togli dalle preferite" else "Metti tra le preferite" }
        refreshTop(); refreshRadio?.invoke(); refreshHome?.invoke()
    }, image = s.favicon, actionIcon = if (fav) "★" else "☆", actionLabel = if (fav) "Togli dalle preferite" else "Metti tra le preferite") { playStation(s) } as LinearLayout
}

/** Il campo di ricerca: tasto «Cerca» accanto e tastiera aperta subito. */
private fun MainActivity.searchBox(body: LinearLayout, hint: String, onSearch: (String) -> Unit): EditText {
    val et = field(hint, null).apply { setSingleLine(); imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH }
    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    row.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
    row.addView(MaterialButton(this).apply { text = "Cerca"; isAllCaps = false; setOnClickListener { onSearch(et.text.toString().trim()) } }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
    body.addView(row)
    et.setOnEditorActionListener { _, _, _ -> onSearch(et.text.toString().trim()); true }
    et.requestFocus()
    et.postDelayed({ (getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.showSoftInput(et, 0) }, 250)
    return et
}

fun MainActivity.stationMenu(s: RadioStation) {
    val fav = repo.favoriteStations().any { it.id == s.id }
    MaterialAlertDialogBuilder(this).setTitle(s.name).setItems(arrayOf("▶ Ascolta", if (fav) "☆ Togli dai preferiti" else "⭐ Metti tra i preferiti")) { _, w ->
        if (w == 0) playStation(s) else { repo.toggleFavorite(s); refreshTop(); refreshRadio?.invoke(); refreshHome?.invoke() }
    }.show()
}

fun MainActivity.openStations(title: String, load: () -> List<RadioStation>) {
    openScreen(title) { body, _ ->
        hintLabel(body, "Cerco le radio…")
        io.execute {
            val list = runCatching { load() }.getOrDefault(emptyList())
            runOnUiThread {
                body.removeAllViews()
                if (list.isEmpty()) hintLabel(body, "Non trovo radio: controlla la connessione.")
                list.forEach { s -> stationRow(body, s, listOf(s.state, s.tags.split(',').firstOrNull().orEmpty(), if (s.bitrate > 0) "${s.bitrate} kbps" else "").filter { it.isNotBlank() }.joinToString(" · ").ifBlank { null }) }
                if (list.isNotEmpty()) hintLabel(body, "Tocca ☆ accanto a una radio per metterla tra le preferite.")
            }
        }
    }
}

fun MainActivity.openStationSearch() {
    openScreen("Cerca una radio") { body, _ ->
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun search(q: String) {
            if (q.length < 2) { toast("Scrivi almeno due lettere"); return }
            results.removeAllViews(); hintLabel(results, "Cerco…")
            io.execute {
                val list = runCatching { repo.searchStations(q) }.getOrDefault(emptyList())
                runOnUiThread {
                    results.removeAllViews()
                    if (list.isEmpty()) hintLabel(results, "Nessuna radio trovata per «$q».")
                    list.forEach { s -> stationRow(results, s, s.state.ifBlank { null }) }
                }
            }
        }
        searchBox(body, "Nome della radio") { search(it) }
        body.addView(results)
    }
}
