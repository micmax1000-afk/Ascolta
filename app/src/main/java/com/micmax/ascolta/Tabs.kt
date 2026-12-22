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
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(24)) }
    root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
    fun render() {
        body.removeAllViews()
        val recent = AudioStore.recent(this).take(8)
        val last = lastStation()
        val queue = AudioQueue.list(this)
        val resume = MusicStore.resume(this)
        val pins = MusicStore.pins(this)
        val music = MusicStore.recents(this).take(8)

        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        body.addView(TextView(this).apply {
            text = when (hour) { in 5..11 -> "Buongiorno"; in 12..17 -> "Buon pomeriggio"; in 18..22 -> "Buonasera"; else -> "Buonanotte" }
            textSize = 28f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
        })
        body.addView(TextView(this).apply {
            text = "Cosa ascoltiamo?"; textSize = 15f; setTextColor(col(R.color.muted)); setPadding(0, dp(2), 0, dp(14))
        })
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            listOf(Triple("Musica", 1, true), Triple("Podcast", 2, false), Triple("Radio", 3, false)).forEach { (label, tab, primary) ->
                addView(TextView(this@buildHomeTab).apply {
                    text = label; textSize = 15f; gravity = Gravity.CENTER
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(if (primary) android.graphics.Color.WHITE else col(R.color.text))
                    background = roundBg(if (primary) col(R.color.accent) else col(R.color.icbg), 24)
                    setPadding(0, dp(12), 0, dp(12)); isClickable = true; isFocusable = true
                    setOnClickListener { showTab(tab) }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        body.addView(TextView(this).apply {
            text = "Cerca un podcast"; textSize = 15f; setTextColor(col(R.color.muted))
            background = roundBg(col(R.color.icbg), 28); setPadding(dp(20), dp(14), dp(20), dp(14))
            isClickable = true; isFocusable = true; setOnClickListener { openPodcastSearch() }
        }, LinearLayout.LayoutParams(-1, -2))

        // in primo piano: l'ultima cosa ascoltata
        val ep = recent.firstOrNull()
        if (resume != null) hero(body, resume.art, R.drawable.ic_tab_music, resume.title.ifBlank { MusicLinks.labelFor(resume.url) }, resume.artist) { openMusicUrl(resume.url) }
        else if (ep != null) hero(body, ep.artwork, R.drawable.ic_tab_mic, ep.title, episodeSub(this, ep)) { playEpisode(ep) }
        else if (last != null) hero(body, last.favicon, R.drawable.ic_tab_radio, last.name, "Ultima radio") { playStation(last) }
        else listOf(Triple("Podcast", R.drawable.ic_tab_mic, 2), Triple("Radio", R.drawable.ic_tab_radio, 3), Triple("Musica", R.drawable.ic_tab_music, 1)).forEach { (t, icon, tab) ->
            hero(body, null, icon, t, "Inizia da qui") { showTab(tab) }
        }

        if (queue.isNotEmpty()) listRow(body, "≡", "In coda: ${queue.size}", null) { openQueue() }
        if (recent.isNotEmpty()) {
            title(body, "Riprendi i podcast")
            recent.take(4).forEach { e ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = roundBg(col(R.color.card), 20, col(R.color.stroke)); setPadding(dp(12), dp(12), dp(12), dp(12))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                    isClickable = true; isFocusable = true; setOnClickListener { playEpisode(e) }
                    setOnLongClickListener { episodeMenu(e); true }
                }
                row.addView(cover(e.artwork, R.drawable.ic_tab_mic, 14, e.podcastTitle), LinearLayout.LayoutParams(dp(64), dp(64)).apply { marginEnd = dp(12) })
                val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                txt.addView(TextView(this).apply { text = e.title; textSize = 15.5f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)) })
                txt.addView(TextView(this).apply { text = listOf(e.podcastTitle, minutesLeft(this@buildHomeTab, e)).filter { it.isNotBlank() }.joinToString(" · "); textSize = 12.5f; maxLines = 1; setTextColor(col(R.color.muted)); setPadding(0, dp(3), 0, 0) })
                val dur = e.durationSec * 1000L; val pos = AudioStore.position(this, e.id)
                if (dur > 0 && pos > 0) txt.addView(progressBar(pos.toDouble() / dur, col(R.color.accent)))
                row.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
                body.addView(row)
            }
        }
        val favs = repo.favoriteStations()
        val stations = (listOfNotNull(last) + favs).distinctBy { it.name }.take(12)
        if (stations.isNotEmpty()) shelf(body, "Le tue radio") { row ->
            stations.forEach { s -> tile(row, s.favicon, R.drawable.ic_tab_radio, s.name, "In diretta", null) { playStation(s) } }
        }
        if (pins.isNotEmpty()) shelf(body, "Musica fissata") { row ->
            pins.forEach { p -> tile(row, p.art, R.drawable.ic_tab_music, p.title, "Tieni premuto per togliere", { MusicStore.removePin(this, p.url); toast("Tolto dai fissati"); render() }) { openMusicUrl(p.url) } }
        }
        if (music.isNotEmpty()) shelf(body, "Ascoltati di recente") { row ->
            music.forEach { m -> tile(row, m.art, R.drawable.ic_tab_music, m.title, m.artist, null) { openMusicUrl(m.url) } }
        }
        val eps = repo.cachedEpisodes().filter { !AudioStore.isFinished(this, it.id) }.take(8)
        if (eps.isNotEmpty()) {
            title(body, "Nuove puntate")
            eps.forEach { e ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    background = roundBg(col(R.color.card), 20, col(R.color.stroke)); setPadding(dp(12), dp(10), dp(8), dp(10))
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                    isClickable = true; isFocusable = true; setOnClickListener { playEpisode(e) }
                    setOnLongClickListener { episodeMenu(e); true }
                }
                row.addView(cover(e.artwork, R.drawable.ic_tab_mic, 14, e.podcastTitle), LinearLayout.LayoutParams(dp(58), dp(58)).apply { marginEnd = dp(12) })
                val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                txt.addView(TextView(this).apply { text = e.title; textSize = 15f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)) })
                txt.addView(TextView(this).apply { text = episodeSub(this@buildHomeTab, e); textSize = 12.5f; maxLines = 1; setTextColor(col(R.color.muted)); setPadding(0, dp(3), 0, 0) })
                row.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
                fun quick(glyph: String, label: String, action: () -> Unit) = TextView(this).apply {
                    text = glyph; textSize = 19f; gravity = Gravity.CENTER; contentDescription = label
                    background = roundBg(col(R.color.icbg), 22); isClickable = true; isFocusable = true
                    setOnClickListener { action() }
                }
                row.addView(quick("＋", "Ascolta dopo") { AudioQueue.add(this, e); toast("Aggiunta alla coda") }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(6) })
                row.addView(quick("⬇", "Scarica") { toast(if (repo.isDownloaded(e)) "Già scaricata" else if (PodcastAuto.download(this, e)) "Scarico…" else "Non riesco a scaricare") }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(6) })
                body.addView(row)
            }
        }
        if (repo.subscriptions().isNotEmpty()) primaryButton("Aggiorna le puntate") {
            toast("Cerco le novità…"); io.execute { repo.refreshEpisodes(); runOnUiThread { render() } }
        }.also { body.addView(it) }
    }
    refreshHome = { render() }
    render()
    if (repo.subscriptions().isNotEmpty() && repo.cachedEpisodes().isEmpty()) io.execute { repo.refreshEpisodes(); runOnUiThread { render() } }
    return root
}

private fun MainActivity.title(parent: LinearLayout, text: String) {
    parent.addView(TextView(this).apply {
        this.text = text; textSize = 22f; setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(col(R.color.text)); setPadding(0, dp(24), 0, dp(12))
    })
}

private fun MainActivity.cover(image: String?, icon: Int, radius: Int, label: String? = null, logo: Boolean = false): FrameLayout = FrameLayout(this).apply {
    val palette = intArrayOf(0xFF1D4E9E.toInt(), 0xFF145A78.toInt(), 0xFF5A328C.toInt(), 0xFFA04628.toInt(), 0xFF287850.toInt(), 0xFF78285A.toInt())
    val seed = kotlin.math.abs(label.orEmpty().hashCode())
    background = android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
        intArrayOf(palette[seed % palette.size], 0xFF10264A.toInt())
    ).apply { cornerRadius = dp(radius).toFloat() }
    clipToOutline = true
    val initials = label.orEmpty().split(' ', '-', '_').filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifBlank { "♪" }
    addView(TextView(context).apply {
        text = initials; textSize = 30f; gravity = Gravity.CENTER
        setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(0xCCFFFFFF.toInt())
    }, FrameLayout.LayoutParams(-1, -1))
    addView(android.widget.ImageView(context).apply { setImageResource(icon); setColorFilter(0x99FFFFFF.toInt()) }, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(8), dp(8)) })
    if (!image.isNullOrBlank()) addView(android.widget.ImageView(context).apply {
        // i loghi radio spesso sono scuri/trasparenti: piastra bianca e immagine intera, così si vedono sempre
        if (logo) { setBackgroundColor(android.graphics.Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10)); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER }
        else scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
        Img.load(image, this)
    }, FrameLayout.LayoutParams(-1, -1))
}

private fun MainActivity.hero(parent: LinearLayout, image: String?, icon: Int, name: String, sub: String, onClick: () -> Unit) {
    val card = cover(image, icon, 24, name, logo = icon == R.drawable.ic_tab_radio)
    card.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(36), dp(18), dp(16))
        background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, 0xEE000000.toInt()))
        addView(TextView(context).apply { text = name; textSize = 22f; maxLines = 2; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(android.graphics.Color.WHITE) })
        addView(TextView(context).apply { text = sub; textSize = 13f; maxLines = 1; setTextColor(0xFFD0D8EA.toInt()) })
    }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    card.isClickable = true; card.isFocusable = true; card.setOnClickListener { onClick() }
    parent.addView(card, LinearLayout.LayoutParams(-1, dp(220)).apply { topMargin = dp(16) })
}

private fun MainActivity.shelf(parent: LinearLayout, name: String, fill: (LinearLayout) -> Unit) {
    title(parent, name)
    val row = LinearLayout(this)
    fill(row)
    parent.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
}

private fun MainActivity.tile(row: LinearLayout, image: String?, icon: Int, name: String, sub: String, onLong: (() -> Unit)?, onClick: () -> Unit) {
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; isClickable = true; isFocusable = true; setOnClickListener { onClick() }
        if (onLong != null) setOnLongClickListener { onLong(); true }
    }
    box.addView(cover(image, icon, 16, name, logo = icon == R.drawable.ic_tab_radio), LinearLayout.LayoutParams(dp(140), dp(140)))
    box.addView(TextView(this).apply { text = name; textSize = 14f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(col(R.color.text)); setPadding(0, dp(8), 0, 0) })
    box.addView(TextView(this).apply { text = sub; textSize = 12f; maxLines = 1; setTextColor(col(R.color.muted)) })
    row.addView(box, LinearLayout.LayoutParams(dp(140), -2).apply { marginEnd = dp(14) })
}

internal fun MainActivity.lastStation(): RadioStation? = runCatching {
    com.google.gson.Gson().fromJson(getSharedPreferences("ascolta", android.content.Context.MODE_PRIVATE).getString("last_station", null), RadioStation::class.java)
}.getOrNull()

/** Griglia di copertine: 3 per riga, titolo sotto, eventuale etichetta sopra l'immagine. */
private fun MainActivity.coverGrid(parent: LinearLayout, items: List<Triple<String?, String, String>>, badge: String?, icon: Int, onLong: ((Int) -> Unit)?, onClick: (Int) -> Unit) {
    val grid = android.widget.GridLayout(this).apply { columnCount = 3 }
    items.forEachIndexed { i, (image, name, sub) ->
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true; isFocusable = true
            setOnClickListener { onClick(i) }
            if (onLong != null) setOnLongClickListener { onLong(i); true }
        }
        val box = cover(image, icon, 18, name, logo = icon == R.drawable.ic_tab_radio)
        if (badge != null) box.addView(TextView(this).apply {
            text = badge; textSize = 9.5f; setTextColor(android.graphics.Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD); background = roundBg(0xCCB3261E.toInt(), 10)
            setPadding(dp(7), dp(3), dp(7), dp(3))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
        cell.addView(box, LinearLayout.LayoutParams(-1, dp(108)))
        cell.addView(TextView(this).apply { text = name; textSize = 13.5f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)); setPadding(0, dp(7), 0, 0) })
        if (sub.isNotBlank()) cell.addView(TextView(this).apply { text = sub; textSize = 11.5f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(col(R.color.muted)) })
        grid.addView(cell, android.widget.GridLayout.LayoutParams().apply {
            width = 0; columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)
            setMargins(dp(5), dp(5), dp(5), dp(10))
        })
    }
    parent.addView(grid)
}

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

    // ricerca nativa compatta in alto: pillola, dettatura vocale e tasto Cerca
    val searchField = field("Cerca musica, artisti, album…", null).apply {
        setSingleLine(); imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        textSize = 16f; setTextColor(col(R.color.text)); setHintTextColor(col(R.color.muted))
        background = roundBg(col(R.color.icbg), 28); gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), 0, dp(12), 0)
        setOnEditorActionListener { _, _, _ -> searchMusic(text.toString()); true }
    }
    val searchRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(6), dp(12), dp(2)) }
    searchRow.addView(searchField, LinearLayout.LayoutParams(0, dp(52), 1f))
    searchRow.addView(TextView(this).apply {
        text = "🎤"; textSize = 20f; gravity = Gravity.CENTER; contentDescription = "Cerca con la voce"
        background = roundBg(col(R.color.icbg), 26); isClickable = true; isFocusable = true
        setOnClickListener { startVoiceSearch() }
    }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginStart = dp(8) })
    searchRow.addView(MaterialButton(this).apply {
        text = "Cerca"; isAllCaps = false; textSize = 16f; cornerRadius = dp(26)
        setOnClickListener { searchMusic(searchField.text.toString()) }
    }, LinearLayout.LayoutParams(-2, dp(52)).apply { marginStart = dp(8) })
    root.addView(searchRow, LinearLayout.LayoutParams(-1, dp(60)))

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

    // scorciatoie native in griglia, etichette pulite senza emoji
    val shortcuts = MusicLinks.SHORTCUTS.map { (label, url) -> label.replace(Regex("^[^A-Za-zÀ-ÿ]+"), "") to { openMusicUrl(url) } } + listOf(
        "Indietro" to { if (w.canGoBack()) w.goBack() },
        "Inizio" to { openMusicUrl(YT_MUSIC_HOME) },
        "Ricarica" to { musicErrorUrl = null; w.reload() },
        "Fissa in Per te" to { pinCurrentMusic() },
        "Lettore" to { if (nowInfo() != null) openPlayer() else toast("Fai partire prima una canzone") }
    )
    val grid = android.widget.GridLayout(this).apply { columnCount = 2; setPadding(dp(8), dp(4), dp(8), dp(4)) }
    shortcuts.forEach { (label, action) ->
        grid.addView(TextView(this).apply {
            text = label; textSize = 15f; gravity = Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text))
            background = roundBg(col(R.color.card), 24, col(R.color.stroke)); setPadding(dp(10), dp(13), dp(10), dp(13))
            isClickable = true; isFocusable = true; setOnClickListener { action() }
        }, android.widget.GridLayout.LayoutParams().apply {
            width = 0; columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)
            setMargins(dp(4), dp(4), dp(4), dp(4))
        })
    }
    root.addView(grid)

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
        if (q.isNotEmpty()) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = roundBg(col(R.color.accent), 22); setPadding(dp(18), dp(16), dp(18), dp(16))
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
                isClickable = true; isFocusable = true; setOnClickListener { openQueue() }
            }
            val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            txt.addView(TextView(this).apply { text = "La tua coda"; textSize = 19f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(android.graphics.Color.WHITE) })
            txt.addView(TextView(this).apply { text = if (q.size == 1) "1 puntata pronta" else "${q.size} puntate pronte"; textSize = 13f; setTextColor(0xFFDCE6FF.toInt()) })
            card.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(TextView(this).apply { text = "▶"; textSize = 22f; gravity = Gravity.CENTER; setTextColor(col(R.color.accent)); background = roundBg(android.graphics.Color.WHITE, 26) }, LinearLayout.LayoutParams(dp(52), dp(52)))
            body.addView(card)
        }
        val recent = AudioStore.recent(this).filter { !AudioStore.isFinished(this, it.id) }.take(8)
        if (recent.isNotEmpty()) {
            title(body, "Continua ad ascoltare")
            val row = LinearLayout(this)
            recent.forEach { e ->
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; isClickable = true; isFocusable = true
                    setOnClickListener { playEpisode(e) }; setOnLongClickListener { episodeMenu(e); true }
                }
                box.addView(cover(e.artwork, R.drawable.ic_tab_mic, 16, e.podcastTitle), LinearLayout.LayoutParams(dp(140), dp(140)))
                val dur = e.durationSec * 1000L; val pos = AudioStore.position(this, e.id)
                if (dur > 0 && pos > 0) box.addView(progressBar(pos.toDouble() / dur, col(R.color.accent)))
                box.addView(TextView(this).apply { text = e.title; textSize = 14f; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(col(R.color.text)); setPadding(0, dp(6), 0, 0) })
                box.addView(TextView(this).apply { text = minutesLeft(this@buildPodcastTab, e); textSize = 12f; setTextColor(col(R.color.muted)) })
                row.addView(box, LinearLayout.LayoutParams(dp(140), -2).apply { marginEnd = dp(14) })
            }
            body.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        }
        if (subs.isEmpty()) {
            hintLabel(body, "Non segui ancora nessun podcast.")
            listRow(body, "🔍", "Cerca un podcast", "Per nome o argomento") { openPodcastSearch() }
            listRow(body, "📥", "Importa da un file OPML", "Il file con l'elenco dei tuoi podcast (anche da Web Launcher)") { importOpml() }
            categoryGrid(body)
            return
        }
        title(body, "I tuoi podcast")
        val sorted = subs.sortedBy { it.title.lowercase() }
        coverGrid(body, sorted.map { Triple(it.artwork, it.title, it.author) }, null, R.drawable.ic_tab_mic,
            { i -> MaterialAlertDialogBuilder(this).setTitle(sorted[i].title).setItems(arrayOf("Non seguire più")) { _, _ -> repo.unsubscribe(sorted[i].feedUrl); render() }.show() }
        ) { i -> openPodcast(sorted[i]) }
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
        if (favs.isNotEmpty()) {
            title(body, "Le tue radio")
            coverGrid(body, favs.map { Triple(it.favicon, it.name, listOf(it.state, it.tags.split(',').firstOrNull().orEmpty()).filter { s -> s.isNotBlank() }.joinToString(" · ")) },
                "● DIRETTA", R.drawable.ic_tab_radio,
                { i -> stationMenu(favs[i]) }
            ) { i -> playStation(favs[i]) }
            hintLabel(body, "Tocca una radio per ascoltarla. Tieni premuto per il menu e i preferiti.")
        } else {
            hintLabel(body, "Non hai ancora radio preferite: cercane una qui sotto e tocca ☆ per salvarla.")
        }
        title(body, "Scopri")
        listRow(body, "🇮🇹", "Le più ascoltate in Italia", null) { openStations("Radio in Italia") { repo.nationalStations() } }
        listRow(body, "🗺", "Per regione", null) {
            MaterialAlertDialogBuilder(this).setTitle("Regione").setItems(AudioRepository.REGIONS.map { it.first }.toTypedArray()) { _, w ->
                val r = AudioRepository.REGIONS[w]; openStations("Radio · ${r.first}") { repo.regionStations(r.second) }
            }.show()
        }
        listRow(body, "🔍", "Cerca una radio", "Per nome") { openStationSearch() }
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
