package com.micmax.ascolta

import android.app.TimePickerDialog
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.C
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun clockText(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

/** Il lettore a schermo intero: copertina a tutto schermo con titolo sopra, comandi grandi, velocità, timer, coda, testo (musica) e volume. */
fun MainActivity.openPlayer() {
    if (nowInfo() == null) { toast("Non sta suonando niente"); return }
    val h = Handler(Looper.getMainLooper())
    val white = android.graphics.Color.WHITE
    val soft = 0xFFB9C9E8.toInt()
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        // Palette blu notte coerente con la home e la navigazione.
        background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xFF183B78.toInt(), 0xFF10264A.toInt(), 0xFF081426.toInt())
        )
    }
    val backdrop = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.45f
        if (android.os.Build.VERSION.SDK_INT >= 31) setRenderEffect(android.graphics.RenderEffect.createBlurEffect(60f, 60f, android.graphics.Shader.TileMode.CLAMP))
    }
    val frame = FrameLayout(this).apply { addView(backdrop, FrameLayout.LayoutParams(-1, -1)); addView(root, FrameLayout.LayoutParams(-1, -1)) }
    val scr = Scr(frame); scr.isPlayer = true
    fun icon(res: Int, size: Int = 28, tint: Int = white) = ImageView(this).apply { setImageResource(res); setColorFilter(tint); layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)) }
    // intestazione
    val clock = TextView(this).apply { textSize = 15f; setTextColor(soft) }
    val sourceName = TextView(this).apply { textSize = 16f; setTextColor(white); setTypeface(typeface, android.graphics.Typeface.BOLD); gravity = Gravity.CENTER }
    val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(10), dp(16), dp(4)) }
    head.addView(icon(R.drawable.ic_down, 30).apply { setPadding(dp(4), dp(4), dp(4), dp(4)); setOnClickListener { pop() }; contentDescription = "Chiudi" }, LinearLayout.LayoutParams(dp(48), dp(48)))
    val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
    mid.addView(TextView(this).apply { text = "IN RIPRODUZIONE DA"; textSize = 11f; letterSpacing = 0.12f; setTextColor(soft); gravity = Gravity.CENTER })
    mid.addView(sourceName)
    head.addView(mid, LinearLayout.LayoutParams(0, -2, 1f)); head.addView(clock)
    root.addView(head)
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(28)) }
    root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))

    // copertina immersiva: occupa tutta la larghezza, con sorgente, cuore e titolo sopra l'immagine
    val side = (resources.displayMetrics.widthPixels - dp(32)).coerceAtMost(dp(460))
    val coverBox = FrameLayout(this).apply {
        background = roundBg(0x33000000, 32)
        clipToOutline = true
        elevation = dp(12).toFloat()
    }
    coverBox.addView(ImageView(this).apply { setImageResource(R.drawable.ic_note); setColorFilter(0x66FFFFFF); setPadding(side / 4, side / 4, side / 4, side / 4) }, FrameLayout.LayoutParams(-1, -1))
    val art = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    coverBox.addView(art, FrameLayout.LayoutParams(-1, -1))
    // velo scuro in basso, così il titolo si legge su qualsiasi copertina
    coverBox.addView(View(this).apply {
        background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x00000000, 0x00000000, 0xD9000000.toInt())
        )
    }, FrameLayout.LayoutParams(-1, -1))
    // sorgente in alto a sinistra, dentro la copertina
    val sourcePill = TextView(this).apply {
        textSize = 12.5f; setTextColor(white); setTypeface(typeface, android.graphics.Typeface.BOLD)
        background = roundBg(0x66000000, 20); setPadding(dp(14), dp(8), dp(14), dp(8))
    }
    coverBox.addView(sourcePill, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(16), dp(16), 0, 0) })
    // cuore in alto a destra, in un cerchio semitrasparente
    val heart = ImageView(this).apply {
        setImageResource(R.drawable.ic_heart); setPadding(dp(13), dp(13), dp(13), dp(13))
        background = roundBg(0x66000000, 28); contentDescription = "Preferita"; visibility = View.GONE
    }
    coverBox.addView(heart, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(14), dp(14), 0) })
    // titolo e sottotitolo grandi, sopra la copertina
    val title = TextView(this).apply { textSize = 27f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(white); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.05f) }
    val sub = TextView(this).apply { textSize = 16f; setTextColor(0xFFD7E2F5.toInt()); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(0, dp(4), 0, 0) }
    coverBox.addView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(20), 0, dp(20), dp(18))
        addView(title); addView(sub)
    }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    body.addView(coverBox, LinearLayout.LayoutParams(-1, side).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(4); bottomMargin = dp(18) })

    // avanzamento
    val seek = SeekBar(this).apply {
        progressTintList = android.content.res.ColorStateList.valueOf(white); thumbTintList = android.content.res.ColorStateList.valueOf(white)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x44FFFFFF)
        minHeight = dp(36); setPadding(dp(6), dp(10), dp(6), dp(10))
    }
    val posT = TextView(this).apply { textSize = 14f; setTextColor(white); setTypeface(typeface, android.graphics.Typeface.BOLD) }
    val durT = TextView(this).apply { textSize = 14f; setTextColor(soft); gravity = Gravity.END }
    val times = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    times.addView(posT, LinearLayout.LayoutParams(0, -2, 1f)); times.addView(durT, LinearLayout.LayoutParams(0, -2, 1f))
    body.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) }); body.addView(times)

    // comandi grandi: precedente e successivo in cerchi, play enorme al centro
    val ctrl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
    fun circleBtn(res: Int, desc: String, f: () -> Unit) = ImageView(this).apply {
        setImageResource(res); setColorFilter(white); setPadding(dp(20), dp(20), dp(20), dp(20))
        background = roundBg(0x2EFFFFFF, 40); contentDescription = desc; isClickable = true; isFocusable = true
        setOnClickListener { f() }
    }
    val prev = circleBtn(R.drawable.ic_prev, "Precedente") { if (active == "web") musicWeb?.evaluateJavascript(MusicWeb.command("prev"), null) else ctl?.seekTo(0) }
    val play = ImageView(this).apply {
        setImageResource(R.drawable.ic_pause); setColorFilter(0xFF10264A.toInt()); setPadding(dp(26), dp(26), dp(26), dp(26))
        background = roundBg(white, 52); elevation = dp(10).toFloat(); contentDescription = "Play o pausa"; isClickable = true; isFocusable = true
        setOnClickListener { togglePlay() }
    }
    val next = circleBtn(R.drawable.ic_next, "Successivo") { if (active == "web") musicWeb?.evaluateJavascript(MusicWeb.command("next"), null) else if (!playNextInQueue()) toast("La coda è vuota") }
    ctrl.addView(prev, LinearLayout.LayoutParams(dp(76), dp(76)))
    ctrl.addView(play, LinearLayout.LayoutParams(dp(104), dp(104)).apply { setMargins(dp(22), 0, dp(22), 0) })
    ctrl.addView(next, LinearLayout.LayoutParams(dp(76), dp(76)))
    body.addView(ctrl, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

    // salti indietro/avanti: due grandi pulsanti a tutta larghezza (podcast e radio; nascosti per la musica web)
    val skipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    fun skipPill(label: String, f: () -> Unit) = TextView(this).apply {
        text = label; textSize = 16f; gravity = Gravity.CENTER; setTextColor(white)
        setTypeface(typeface, android.graphics.Typeface.BOLD); background = roundBg(0x2EFFFFFF, 24)
        setPadding(dp(12), dp(16), dp(12), dp(16)); isClickable = true; isFocusable = true
        setOnClickListener { f() }
    }
    val back = skipPill("↺  15 secondi") { ctl?.seekBack() }
    val fwd = skipPill("30 secondi  ↻") { ctl?.seekForward() }
    skipRow.addView(back, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
    skipRow.addView(fwd, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(6) })
    body.addView(skipRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

    // pulsanti
    val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(0, dp(14), 0, dp(6)) }
    body.addView(android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
    // volume
    val am = getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
    val vol = SeekBar(this).apply {
        max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC); progress = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        progressTintList = android.content.res.ColorStateList.valueOf(white); thumbTintList = android.content.res.ColorStateList.valueOf(white)
        progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x44FFFFFF)
    }
    val volRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    volRow.addView(TextView(this).apply { text = "🔈"; textSize = 18f })
    volRow.addView(vol, LinearLayout.LayoutParams(0, -2, 1f))
    volRow.addView(TextView(this).apply { text = "🔊"; textSize = 18f })
    body.addView(volRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    val lyricsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = roundBg(0x1AFFFFFF, 24); setPadding(dp(16), dp(14), dp(16), dp(14)); visibility = View.GONE }
    body.addView(lyricsBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

    var lastKey = ""; var lines: List<Lyrics.Line> = emptyList(); var lineViews: List<TextView> = emptyList(); var activeLine = -2
    var dragging = false; var draggingVol = false; var showLyrics = false; var lyricsLoaded = false
    fun station(): RadioStation? = if (active == "exo" && ctl?.currentMediaItem?.mediaId?.startsWith("radio:") == true) lastStation() else null
    fun updateHeart() {
        val s = station()
        when {
            s != null -> { heart.visibility = View.VISIBLE; heart.contentDescription = "Radio preferita"; heart.setImageResource(if (repo.favoriteStations().any { it.id == s.id }) R.drawable.ic_heart_on else R.drawable.ic_heart) }
            active == "web" -> { heart.visibility = View.VISIBLE; heart.contentDescription = "Mi piace"; heart.setImageResource(if (webState.liked == true) R.drawable.ic_heart_on else R.drawable.ic_heart) }
            else -> heart.visibility = View.GONE
        }
    }
    heart.setOnClickListener {
        val s = station()
        if (s != null) { val on = repo.toggleFavorite(s); toast(if (on) "⭐ Radio preferita" else "Tolta dai preferiti"); updateHeart(); refreshRadio?.invoke(); refreshHome?.invoke() }
        else if (active == "web") musicCommand("like")
    }

    lateinit var loadLyrics: (String, String, Long) -> Unit
    fun pill(text: String, f: () -> Unit) = TextView(this).apply {
        this.text = text; textSize = 15f; maxLines = 1; isSingleLine = true; setTextColor(white); setTypeface(typeface, android.graphics.Typeface.BOLD); background = roundBg(0x40FFFFFF, 24); setPadding(dp(18), dp(13), dp(18), dp(13)); isClickable = true; isFocusable = true; setOnClickListener { f() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4); marginEnd = dp(4) }
    }
    fun buildChips() {
        chips.removeAllViews()
        if (active == "exo") {
            val sp = ctl?.playbackParameters?.speed ?: 1f
            chips.addView(pill("⚡ ${if (sp % 1f == 0f) sp.toInt().toString() else sp.toString()}×") {
                val speeds = floatArrayOf(0.8f, 1f, 1.25f, 1.5f, 1.75f, 2f)
                MaterialAlertDialogBuilder(this).setTitle("Velocità").setItems(speeds.map { "$it×" }.toTypedArray()) { _, w ->
                    ctl?.setPlaybackSpeed(speeds[w])
                    val feed = ctl?.mediaMetadata?.extras?.getString("feed")
                    if (feed != null) PodcastPrefs.set(this, feed, PodcastPrefs.get(this, feed).copy(speed = speeds[w]))
                    buildChips()
                }.show()
            })
        } else {
            chips.addView(pill(if (webState.liked == true) "❤️ Mi piace" else "🤍 Mi piace") { musicCommand("like") })
            chips.addView(pill(if (webState.shuffle == true) "🔀 Casuale ✓" else "🔀 Casuale") { musicCommand("shuffle") })
            chips.addView(pill(when (webState.repeat) { "one" -> "🔁 Ripeti uno"; "all" -> "🔁 Ripeti tutti"; else -> "🔁 Ripeti" }) { musicCommand("repeat") })
            chips.addView(pill("📋 Coda") { musicCommand("queue"); openMusicUrl(webState.url.ifBlank { musicUrl }) })
            chips.addView(pill("📻 Radio") {
                val url = MusicLinks.radioUrl(webState.videoId)
                if (url != null) openMusicUrl(url) else musicCommand("radio")
            })
            chips.addView(pill("📌 Fissa") { pinCurrentMusic() })
            chips.addView(pill("↗ Condividi") { shareCurrentMusic() })
            chips.addView(pill(if (showLyrics) "📝 Nascondi il testo" else "📝 Testo") {
                showLyrics = !showLyrics
                if (showLyrics && !lyricsLoaded) nowInfo()?.let { loadLyrics(it.first, it.second, webState.durMs / 1000) }
                lyricsBox.visibility = if (showLyrics && lyricsLoaded) View.VISIBLE else View.GONE
                buildChips()
            })
        }
        chips.addView(pill(if (sleepAt > 0) "⏲ ${((sleepAt - System.currentTimeMillis()) / 60000 + 1)} min" else "⏲ Timer") {
            val opts = mutableListOf("15 minuti" to 15, "30 minuti" to 30, "45 minuti" to 45, "1 ora" to 60, "1 ora e mezza" to 90)
            val dur = ctl?.duration ?: C.TIME_UNSET
            if (active == "exo" && dur != C.TIME_UNSET && dur > 0) opts += "Alla fine della puntata" to (((dur - (ctl?.currentPosition ?: 0L)) / 60000).toInt() + 1)
            if (sleepAt > 0) opts += "Spegni il timer" to 0
            MaterialAlertDialogBuilder(this).setTitle("Timer del sonno").setItems(opts.map { it.first }.toTypedArray()) { _, w -> setSleep(opts[w].second); buildChips() }.show()
        })
        if (active == "exo") chips.addView(pill("📋 Coda") { openQueue() })
    }

    loadLyrics = { t: String, a: String, durSec: Long ->
        lyricsBox.removeAllViews(); lines = emptyList(); lineViews = emptyList(); activeLine = -2; lyricsLoaded = true
        lyricsBox.visibility = if (showLyrics) View.VISIBLE else View.GONE
        lyricsBox.addView(TextView(this).apply { text = "Cerco il testo…"; textSize = 13f; setTextColor(soft) })
        io.execute {
            val r = Lyrics.fetch(this, t, a, durSec)
            runOnUiThread {
                if (stack.lastOrNull() !== scr) return@runOnUiThread
                lyricsBox.removeAllViews()
                when (r) {
                    is Lyrics.Result.Synced -> {
                        lines = r.lines
                        lineViews = r.lines.take(200).map { l -> TextView(this).apply { text = l.text.ifBlank { "♪" }; textSize = 16f; gravity = Gravity.CENTER; setTextColor(soft); setPadding(0, dp(5), 0, dp(5)) }.also { lyricsBox.addView(it) } }
                    }
                    is Lyrics.Result.Plain -> lyricsBox.addView(TextView(this).apply { text = r.text; textSize = 15f; gravity = Gravity.CENTER; setTextColor(white); setLineSpacing(0f, 1.2f) })
                    is Lyrics.Result.Instrumental -> lyricsBox.addView(TextView(this).apply { text = "♪ Brano strumentale"; textSize = 14f; setTextColor(soft) })
                    else -> lyricsBox.addView(TextView(this).apply { text = "Testo non trovato"; textSize = 13f; setTextColor(soft) })
                }
            }
        }
    }

    fun tick() {
        val info = nowInfo() ?: run { pop(); return }
        val web = active == "web"
        val key = info.first + "|" + info.second + "|" + active + "|" + webState.liked + "|" + webState.shuffle + "|" + webState.repeat
        if (key != lastKey) {
            lastKey = key
            title.text = info.first; sub.text = info.second
            sourceName.text = if (web) "YouTube Music" else if (ctl?.currentMediaItem?.mediaId?.startsWith("radio:") == true) "Radio" else "Podcast"
            sourcePill.text = sourceName.text
            art.setImageDrawable(null)
            if (info.third != null) { Img.load(info.third!!, art); Img.load(info.third!!, backdrop) }
            buildChips(); updateHeart()
            lyricsBox.removeAllViews(); lines = emptyList(); lineViews = emptyList(); lyricsLoaded = false; lyricsBox.visibility = View.GONE
            // il testo si cerca solo se l'hai chiesto (pulsante «Testo»); cambiando brano lo cerca di nuovo
            if (web && showLyrics && info.first.isNotBlank()) loadLyrics(info.first, info.second, webState.durMs / 1000)
        }
        play.setImageResource(if (isPlayingNow()) R.drawable.ic_pause else R.drawable.ic_play)
        skipRow.visibility = if (web) View.GONE else View.VISIBLE
        val c = ctl
        val pos: Long; val dur: Long; val live: Boolean
        if (web) { pos = webState.posMs; dur = webState.durMs; live = false }
        else { live = c?.isCurrentMediaItemLive == true || (c?.duration ?: C.TIME_UNSET) == C.TIME_UNSET; pos = c?.currentPosition ?: 0; dur = if (live) 0 else c?.duration ?: 0 }
        seek.visibility = if (live) View.INVISIBLE else View.VISIBLE
        posT.text = if (live) "🔴 In diretta" else clockText(pos); durT.text = if (live || dur <= 0) "" else "−" + clockText(dur - pos)
        if (!dragging && dur > 0) { seek.max = dur.toInt().coerceAtMost(Int.MAX_VALUE); seek.progress = pos.toInt().coerceAtMost(seek.max) }
        if (!draggingVol) vol.progress = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
        clock.text = SimpleDateFormat("HH:mm", Locale.ITALIAN).format(Date())
        if (lines.isNotEmpty() && lineViews.isNotEmpty()) {
            val idx = Lyrics.activeIndex(lines, pos).coerceAtMost(lineViews.size - 1)
            if (idx != activeLine) {
                activeLine = idx
                lineViews.forEachIndexed { i, v -> v.setTextColor(if (i == idx) white else soft); v.textSize = if (i == idx) 19f else 16f; v.setTypeface(null, if (i == idx) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL) }
                if (idx >= 0) (root.getChildAt(1) as? ScrollView)?.smoothScrollTo(0, (lyricsBox.top + lineViews[idx].top - dp(160)).coerceAtLeast(0))
            }
        }
    }
    seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) posT.text = clockText(p.toLong()) }
        override fun onStartTrackingTouch(s: SeekBar?) { dragging = true }
        override fun onStopTrackingTouch(s: SeekBar?) {
            dragging = false
            val p = (s?.progress ?: 0).toLong()
            if (active == "web") musicWeb?.evaluateJavascript(MusicWeb.command("seek", p), null) else ctl?.seekTo(p)
        }
    })
    vol.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) runCatching { am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, p, 0) } }
        override fun onStartTrackingTouch(s: SeekBar?) { draggingVol = true }
        override fun onStopTrackingTouch(s: SeekBar?) { draggingVol = false }
    })
    val loop = object : Runnable { override fun run() { tick(); h.postDelayed(this, 500) } }
    scr.onClose = { h.removeCallbacksAndMessages(null); onPlayerTick = null; runOnUiThread { updateMini() } }
    onPlayerTick = { tick() }
    push(scr)
    loop.run()
}

// ======================= Sveglia con la radio =======================

fun MainActivity.openRadioAlarm() {
    openScreen("Sveglia con la radio") { body, scr ->
        fun render() {
            body.removeAllViews()
            val on = RadioAlarm.enabled(this); val h = RadioAlarm.hour(this); val m = RadioAlarm.minute(this); val wd = RadioAlarm.weekdaysOnly(this)
            val st = RadioAlarm.station(this)
            hintLabel(body, "Ti sveglia con una radio preferita. Se la radio non parte, suona la sveglia del telefono.")
            listRow(body, if (on) "⏰" else "🔕", if (on) "Sveglia accesa" else "Sveglia spenta", if (on) "Prossima: " + SimpleDateFormat("EEE d MMM HH:mm", Locale.ITALIAN).format(Date(RadioAlarm.next(System.currentTimeMillis(), h, m, wd))) else "Tocca per accenderla") {
                if (!on && st == null) { toast("Scegli prima una radio"); return@listRow }
                if (!on) ensureNotificationPermission()
                RadioAlarm.set(this, !on, h, m, wd, st); render()
            }
            listRow(body, "🕖", "Ora", "%02d:%02d".format(h, m)) {
                TimePickerDialog(this, { _, hh, mm -> RadioAlarm.set(this, on, hh, mm, wd, st); render() }, h, m, true).show()
            }
            listRow(body, "📅", if (wd) "Solo nei giorni feriali" else "Tutti i giorni", "Tocca per cambiare") { RadioAlarm.set(this, on, h, m, !wd, st); render() }
            listRow(body, "📻", st?.name ?: "Scegli la radio", if (st == null) "Una delle tue preferite" else "Tocca per cambiarla") {
                val favs = repo.favoriteStations()
                if (favs.isEmpty()) { toast("Metti prima una radio tra le preferite (la stellina ☆ nella scheda Radio)"); return@listRow }
                MaterialAlertDialogBuilder(this).setTitle("Radio").setItems(favs.map { it.name }.toTypedArray()) { _, w -> RadioAlarm.set(this, on, h, m, wd, favs[w]); render() }.show()
            }
        }
        scr.refresh = { render() }
        render()
    }
}

// ======================= Impostazioni =======================

fun MainActivity.openSettings() {
    val sp = getSharedPreferences("ascolta", android.content.Context.MODE_PRIVATE)
    openScreen("Impostazioni") { body, scr ->
        fun render() {
            body.removeAllViews()
            sectionLabel(body, "ASPETTO")
            listRow(body, "🎨", "Tema", listOf("Come il telefono", "Chiaro", "Scuro")[themeChoice()]) {
                MaterialAlertDialogBuilder(this).setTitle("Tema").setSingleChoiceItems(arrayOf("Come il telefono", "Chiaro", "Scuro"), themeChoice()) { dl, w -> dl.dismiss(); setThemeChoice(w) }.show()
            }
            sectionLabel(body, "PODCAST")
            val speed = sp.getFloat("speed", 1f)
            listRow(body, "⚡", "Velocità generale", "$speed×") {
                val speeds = floatArrayOf(0.8f, 1f, 1.25f, 1.5f, 1.75f, 2f)
                MaterialAlertDialogBuilder(this).setTitle("Velocità").setItems(speeds.map { "$it×" }.toTypedArray()) { _, w -> sp.edit().putFloat("speed", speeds[w]).apply(); render() }.show()
            }
            val skip = sp.getBoolean("skipSilence", false)
            listRow(body, if (skip) "🔇" else "🔈", if (skip) "Salto i silenzi: sì" else "Salto i silenzi: no", "Accorcia le pause nei parlati") { sp.edit().putBoolean("skipSilence", !skip).apply(); render() }
            val auto = PodcastAuto.enabled(this)
            listRow(body, "⬇", if (auto) "Scarico le puntate nuove col wifi: sì" else "Scarico le puntate nuove col wifi: no", "Le ultime puntate dei podcast che segui, solo col wifi e la batteria non scarica") { PodcastAuto.setEnabled(this, !auto); render() }
            val clean = PodcastAuto.cleanup(this)
            listRow(body, "🧹", if (clean) "Tolgo le puntate ascoltate: sì" else "Tolgo le puntate ascoltate: no", "Libera spazio dai file già ascoltati") { PodcastAuto.setCleanup(this, !clean); render() }
            sectionLabel(body, "MUSICA")
            val ad = MusicStore.adStats(this)
            listRow(body, "📺", "Pubblicità saltate: ${ad.count}", "Tempo risparmiato stimato ${clockText(ad.savedSec * 1000)} · ultimo segnale: ${ad.lastSignal.ifBlank { "—" }}") {
                MaterialAlertDialogBuilder(this).setTitle("Statistiche pubblicità")
                    .setMessage("Azzerare il contatore delle pubblicità saltate?")
                    .setPositiveButton("Azzera") { _, _ -> MusicStore.clearAdStats(this); render() }
                    .setNegativeButton("Annulla", null).show()
            }
            listRow(body, "🕘", "Cronologia ricerche musica", if (MusicStore.searches(this).isEmpty()) "Vuota" else "${MusicStore.searches(this).size} ricerche salvate sul telefono") {
                if (MusicStore.searches(this).isNotEmpty()) MaterialAlertDialogBuilder(this).setTitle("Cronologia ricerche")
                    .setMessage("Cancellare le ricerche di musica salvate?")
                    .setPositiveButton("Cancella") { _, _ -> MusicStore.clearSearches(this); refreshMusic?.invoke(); render() }
                    .setNegativeButton("Annulla", null).show()
            }
            sectionLabel(body, "RADIO")
            listRow(body, "⏰", "Sveglia con la radio", if (RadioAlarm.enabled(this)) "Accesa · %02d:%02d".format(RadioAlarm.hour(this), RadioAlarm.minute(this)) else "Spenta") { openRadioAlarm() }
            sectionLabel(body, "I MIEI DATI")
            listRow(body, "📤", "Esporta i miei dati", "Podcast, radio preferite e coda in un file") { shareFile("ascolta.json", "application/json", Backup.export(this)) }
            listRow(body, "📥", "Importa da un file", "Un file di Ascolta (.json) oppure un elenco di podcast (OPML)") { importFile() }
            listRow(body, "🎙", "Esporta i podcast (OPML)", "Il formato che capiscono tutte le app di podcast") { shareFile("podcast.opml", "text/x-opml", Opml.build(repo.subscriptions())) }
            sectionLabel(body, "AGGIORNAMENTI")
            val lastCheck = Updater.lastCheck(this)
            val lastText = if (lastCheck > 0) " · ultimo controllo ${SimpleDateFormat("d MMM, HH:mm", Locale.ITALIAN).format(Date(lastCheck))}" else ""
            listRow(body, "🔄", "Controlla aggiornamenti", "Versione ${Updater.installedName(this)} (build ${Updater.installedCode(this)})$lastText") { checkForUpdate(manual = true) }
            val autoUpdate = Updater.autoCheck(this)
            listRow(body, "🔔", if (autoUpdate) "Avvisami delle nuove versioni: sì" else "Avvisami delle nuove versioni: no", "Controllo automatico ogni 12 ore, con una notifica se c'è una versione nuova") {
                Updater.setAutoCheck(this, !autoUpdate)
                if (!autoUpdate) ensureNotificationPermission()
                render()
            }
            sectionLabel(body, "INFO")
            hintLabel(body, "Podcast: elenco di Apple Podcasts. Radio: radio-browser.info. Testi delle canzoni: LRCLIB. La musica è la pagina di YouTube Music: se la pagina cambia, qualche tasto del lettore può smettere di funzionare. Ricerche, brani recenti, fissati e statistiche restano sul telefono.")
        }
        scr.refresh = { render() }
        render()
    }
}

// ======================= File =======================

internal var fileCb: ((android.net.Uri) -> Unit)? = null

fun MainActivity.pickFile(cb: (android.net.Uri) -> Unit) { fileCb = cb; filePicker.launch(arrayOf("*/*")) }

fun MainActivity.shareFile(name: String, mime: String, text: String) {
    runCatching {
        val dir = File(cacheDir, "share").apply { mkdirs() }
        val f = File(dir, name).apply { writeText(text) }
        val u = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.files", f)
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = mime; putExtra(Intent.EXTRA_STREAM, u); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "Salva o condividi il file"))
    }.onFailure { toast("Non riesco a creare il file") }
}

fun MainActivity.importFile() {
    pickFile { uri ->
        io.execute {
            val text = runCatching { contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull().orEmpty()
            val r = Backup.importText(this, text)
            runOnUiThread { if (r == null) toast("Questo file non contiene podcast o radio") else { toast("✓ $r"); refreshTop(); refreshPodcasts?.invoke(); refreshRadio?.invoke(); refreshHome?.invoke() } }
        }
    }
}

fun MainActivity.importOpml() = importFile()
