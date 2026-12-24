package com.micmax.ascolta

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.view.Gravity
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executors

/** Una schermata: la vista, cosa fare quando si chiude e come ridisegnarla quando ci si torna. */
class Scr(val view: View) {
    var onClose: (() -> Unit)? = null
    var refresh: (() -> Unit)? = null
    var back: (() -> Boolean)? = null
    var isPlayer = false
}

class MainActivity : AppCompatActivity() {
    val io = Executors.newSingleThreadExecutor()
    val repo by lazy { AudioRepository(this) }
    private val main = Handler(Looper.getMainLooper())

    private lateinit var host: FrameLayout
    private lateinit var mini: LinearLayout
    private lateinit var tabBar: LinearLayout
    val stack = ArrayList<Scr>()
    private val tabViews = arrayOfNulls<View>(4)
    var tab = 0
    private val tabLabels = listOf("Per te", "Musica", "Podcast", "Radio")
    private val tabIcons = listOf(R.drawable.ic_tab_home, R.drawable.ic_tab_music, R.drawable.ic_tab_mic, R.drawable.ic_tab_radio)

    fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    // ======================= riproduzione =======================

    var ctl: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    /** Chi sta suonando: «exo» (podcast e radio), «web» (YouTube Music) o nessuno. */
    var active: String? = null
    var webState = WebState()
    var musicWeb: WebView? = null
    /** Pagina corrente di YouTube Music, avanzamento del caricamento ed eventuale errore da mostrare. */
    var musicUrl: String = YT_MUSIC_HOME
    var musicProgress = 100
    var musicErrorUrl: String? = null
    private var lastResumeSave = 0L
    private var lastRecentKey = ""
    var sleepAt = 0L
    private val sleepRunner = Runnable { sleepAt = 0L; pauseAll(); toast("😴 Timer del sonno: fermo la riproduzione"); updateMini() }
    var onPlayerTick: (() -> Unit)? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) { active = "exo"; pauseWeb(); MusicService.dismiss(this@MainActivity) }; updateMini(); onPlayerTick?.invoke() }
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) { updateMini(); onPlayerTick?.invoke() }
        override fun onPlaybackStateChanged(playbackState: Int) { updateMini(); onPlayerTick?.invoke() }
    }

    private fun connect() {
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val f = MediaController.Builder(this, token).buildAsync()
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            ctl = c; c.addListener(playerListener)
            if (active == null && c.mediaItemCount > 0) active = "exo"
            pending.toList().forEach { it(c) }; pending.clear()
            updateMini()
        }, ContextCompat.getMainExecutor(this))
    }

    fun withCtl(f: (MediaController) -> Unit) { val c = ctl; if (c != null) f(c) else pending += f }

    val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) fileCb?.invoke(u) }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val voiceSearch = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val q = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim().orEmpty()
        if (q.isNotBlank()) searchMusic(q) else if (r.resultCode == RESULT_OK) toast("Non ho capito, riprova")
    }

    /** Ricerca a voce nella musica (il riconoscimento lo fa il telefono, senza permessi nuovi). */
    fun startVoiceSearch() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Che musica cerchi?")
        }
        runCatching { voiceSearch.launch(i) }.onFailure { toast("Sul telefono non c'è la dettatura vocale") }
    }

    /** Cerca nella musica: cronologia locale e risultati di YouTube Music. */
    fun searchMusic(query: String) {
        val q = query.trim()
        if (q.length < 2) { toast("Scrivi almeno due lettere"); return }
        MusicStore.addSearch(this, q)
        openMusicUrl(MusicLinks.searchUrl(q))
        refreshMusic?.invoke()
    }

    /** Apre un indirizzo di YouTube Music nella scheda Musica (scorciatoie, fissati, link ricevuti). */
    fun openMusicUrl(url: String) {
        val target = MusicLinks.normalize(url) ?: run { toast("Questo link non è di YouTube Music"); return }
        musicErrorUrl = null
        val w = musicWebView()
        if (w.url != target) w.loadUrl(target)
        musicUrl = target
        if (stack.size == 1) showTab(1) else { while (stack.size > 1) pop(); showTab(1) }
    }

    /** Un comando alla pagina di YouTube Music (lettore, notifica, cuffie). */
    fun musicCommand(cmd: String, value: Long = 0) {
        if (cmd == "play" || cmd == "toggle") ensureNotificationPermission()
        musicWeb?.evaluateJavascript(MusicWeb.command(cmd, value), null)
    }

    /** Fissa la pagina/brano/playlist corrente in «Per te». */
    fun pinCurrentMusic() {
        val url = webState.url.ifBlank { musicUrl }
        val title = webState.title.ifBlank { MusicLinks.labelFor(url) }
        val art = webState.art.ifBlank { null }
        if (MusicStore.addPin(this, MusicPin(title, url, art))) { toast("📌 Fissato in «Per te»"); refreshHome?.invoke() }
        else toast("Questa pagina non si può fissare")
    }

    /** Condivide il brano corrente con il foglio di condivisione del telefono. */
    fun shareCurrentMusic() {
        val url = webState.url.ifBlank { musicUrl }
        val text = listOf(webState.title, webState.artist).filter { it.isNotBlank() }.joinToString(" · ")
        runCatching {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, if (text.isBlank()) url else "$text\n$url")
            }, "Condividi il brano"))
        }.onFailure { toast("Non riesco a condividere") }
    }
    fun ensureNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            runCatching { notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    }

    fun playEpisode(e: Episode) {
        ensureNotificationPermission()
        withCtl { c ->
            val uri = if (repo.isDownloaded(e)) Uri.fromFile(repo.localFile(e)).toString() else e.audioUrl
            c.setMediaItem(episodeItem(this, e, uri), PodcastPrefs.startAt(this, e))
            c.setPlaybackSpeed(PodcastPrefs.speed(this, e.feedUrl))
            c.prepare(); c.play()
            AudioStore.addRecent(this, e); AudioStore.setLast(this, "podcast")
            active = "exo"; pauseWeb(); updateMini()
        }
    }

    fun playStation(s: RadioStation) {
        ensureNotificationPermission()
        withCtl { c ->
            val md = MediaMetadata.Builder().setTitle(s.name).setArtist(listOf("Radio", s.state).filter { it.isNotBlank() }.joinToString(" · ")).setIsPlayable(true)
                .apply { s.favicon?.let { setArtworkUri(Uri.parse(it)) } }.build()
            c.setMediaItem(MediaItem.Builder().setMediaId("radio:" + s.id).setUri(s.url).setMediaMetadata(md).build())
            c.setPlaybackSpeed(1f); c.prepare(); c.play()
            getSharedPreferences("ascolta", MODE_PRIVATE).edit().putString("last_station", com.google.gson.Gson().toJson(s)).apply()
            AudioStore.setLast(this, "radio")
            active = "exo"; pauseWeb(); updateMini()
        }
    }

    /** Fa partire la prossima puntata in coda; false se la coda è vuota. */
    fun playNextInQueue(): Boolean { val e = AudioQueue.pop(this) ?: return false; playEpisode(e); return true }

    fun togglePlay() {
        if (active == "web") { musicCommand("toggle"); return }
        withCtl { c -> if (c.isPlaying) c.pause() else { if (c.playbackState == Player.STATE_IDLE) c.prepare(); c.play() } }
    }
    fun pauseWeb() { musicWeb?.evaluateJavascript(MusicWeb.command("pause"), null) }
    fun pauseAll() { pauseWeb(); ctl?.pause() }
    fun isPlayingNow(): Boolean = if (active == "web") webState.playing else ctl?.isPlaying == true

    fun setSleep(minutes: Int) {
        main.removeCallbacks(sleepRunner)
        if (minutes <= 0) { sleepAt = 0L; toast("Timer del sonno spento"); updateMini(); return }
        sleepAt = System.currentTimeMillis() + minutes * 60_000L
        main.postDelayed(sleepRunner, minutes * 60_000L)
        toast("😴 Mi fermo tra $minutes minuti"); updateMini()
    }

    // ======================= schermate =======================

    /** Le schermate si appoggiano sopra la prima, che resta sempre attaccata sotto: così la pagina di
     *  YouTube Music non viene mai staccata (staccandola, il telefono ferma la musica). */
    private fun cover(v: View) {
        if (v.background == null) v.setBackgroundColor(col(R.color.bg))
        v.isClickable = true   // i tocchi non passano alla schermata di sotto
    }

    fun push(s: Scr) {
        stack += s
        if (stack.size == 1) { host.removeAllViews(); host.addView(s.view, FrameLayout.LayoutParams(-1, -1)) }
        else {
            while (host.childCount > 1) host.removeViewAt(host.childCount - 1)
            (s.view.parent as? android.view.ViewGroup)?.removeView(s.view)
            cover(s.view); host.addView(s.view, FrameLayout.LayoutParams(-1, -1))
        }
        chrome()
    }

    fun pop() {
        if (stack.size <= 1) return
        stack.removeLast().onClose?.invoke()
        while (host.childCount > 1) host.removeViewAt(host.childCount - 1)
        if (stack.size > 1) { val v = stack.last().view; (v.parent as? android.view.ViewGroup)?.removeView(v); cover(v); host.addView(v, FrameLayout.LayoutParams(-1, -1)) }
        chrome()
        stack.last().refresh?.invoke()
    }

    fun refreshTop() { stack.lastOrNull()?.refresh?.invoke() }

    /** La barra delle schede e il mini lettore si vedono solo dove servono. */
    private fun chrome() {
        tabBar.visibility = if (stack.size == 1) View.VISIBLE else View.GONE
        updateMini()
    }

    fun header(title: String, action: String?, onAction: (() -> Unit)?, back: Boolean = true): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(8), dp(12), dp(8))
        if (back) addView(TextView(this@MainActivity).apply { text = "‹"; textSize = 32f; gravity = Gravity.CENTER; setTextColor(col(R.color.text)); contentDescription = "Indietro"; setOnClickListener { pop() } }, LinearLayout.LayoutParams(dp(48), dp(44)))
        addView(TextView(this@MainActivity).apply {
            text = title; textSize = 19f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(col(R.color.text)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            if (!back) setPadding(dp(12), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (action != null) addView(TextView(this@MainActivity).apply {
            text = action; textSize = 15f; setTextColor(android.graphics.Color.WHITE); setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = roundBg(col(R.color.accent), 18); setPadding(dp(16), dp(8), dp(16), dp(8)); setOnClickListener { onAction?.invoke() }
        })
    }

    /** Una pagina con titolo e freccia indietro. */
    fun openScreen(title: String, action: String? = null, onAction: (() -> Unit)? = null, build: (body: LinearLayout, scr: Scr) -> Unit): Scr {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        val scr = Scr(root)
        root.addView(header(title, action, onAction))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(4), dp(12), dp(24)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        build(body, scr)
        push(scr)
        return scr
    }

    // ======================= mini lettore e schede =======================

    private lateinit var miniArt: ImageView
    private lateinit var miniTitle: TextView
    private lateinit var miniSub: TextView
    private lateinit var miniPlay: ImageView
    private lateinit var miniProgress: android.widget.ProgressBar

    /** Titolo, sottotitolo e copertina di quello che suona. */
    fun nowInfo(): Triple<String, String, String?>? = when (active) {
        "web" -> if (webState.has || webState.playing) Triple(webState.title.ifBlank { "In riproduzione" }, webState.artist.ifBlank { "YouTube Music" }, webState.art.ifBlank { null }) else null
        "exo" -> ctl?.takeIf { it.mediaItemCount > 0 }?.mediaMetadata?.let { Triple(it.title?.toString().orEmpty(), it.artist?.toString().orEmpty(), it.artworkUri?.toString()) }
        else -> null
    }

    fun updateMini() {
        if (!::mini.isInitialized) return
        val info = nowInfo()
        val onPlayer = stack.lastOrNull()?.isPlayer == true
        mini.visibility = if (info == null || onPlayer) View.GONE else View.VISIBLE
        (mini.parent as? View)?.visibility = mini.visibility
        if (info == null) return
        miniTitle.text = info.first.ifBlank { "In riproduzione" }
        miniSub.text = info.second + if (sleepAt > 0) " · 😴" else ""
        miniPlay.setImageResource(if (isPlayingNow()) R.drawable.ic_pause else R.drawable.ic_play)
        if (info.third != null) Img.load(info.third!!, miniArt) else miniArt.setImageDrawable(null)
        val dur = if (active == "web") webState.durMs else ctl?.duration ?: 0L
        val pos = if (active == "web") webState.posMs else ctl?.currentPosition ?: 0L
        miniProgress.visibility = if (dur > 0) View.VISIBLE else View.GONE
        if (dur > 0) miniProgress.progress = (pos * 1000 / dur).toInt().coerceIn(0, 1000)
    }

    private fun buildChrome(): LinearLayout {
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(col(R.color.bg)) }
        host = FrameLayout(this).apply { setBackgroundColor(col(R.color.bg)) }
        outer.addView(host, LinearLayout.LayoutParams(-1, 0, 1f))
        mini = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF1D4E9E.toInt(), 0xFF10264A.toInt())
            ).apply { cornerRadius = dp(22).toFloat() }
            setPadding(dp(10), dp(9), dp(10), dp(9)); visibility = View.GONE
            elevation = dp(9).toFloat()
            isClickable = true; isFocusable = true
            setOnClickListener { openPlayer() }
        }
        miniArt = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = roundBg(0x33FFFFFF, 14); clipToOutline = true }
        mini.addView(miniArt, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(12) })
        val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL }
        miniTitle = TextView(this).apply { textSize = 15f; setTextColor(android.graphics.Color.WHITE); setTypeface(typeface, android.graphics.Typeface.BOLD); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        miniSub = TextView(this).apply { textSize = 12.5f; setTextColor(0xFFB9C9E8.toInt()); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        txt.addView(miniTitle); txt.addView(miniSub)
        mini.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
        miniPlay = ImageView(this).apply {
            setColorFilter(0xFF10264A.toInt())
            setPadding(dp(13), dp(13), dp(13), dp(13))
            background = roundBg(android.graphics.Color.WHITE, 28)
            contentDescription = "Avvia o ferma"
            isClickable = true; isFocusable = true
            setOnClickListener { togglePlay() }
        }
        mini.addView(miniPlay, LinearLayout.LayoutParams(dp(52), dp(52)))
        val miniWrap = FrameLayout(this)
        miniWrap.addView(mini, FrameLayout.LayoutParams(-1, -2))
        miniProgress = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progress = 0; visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x44FFFFFF)
        }
        miniWrap.addView(miniProgress, FrameLayout.LayoutParams(-1, dp(4), Gravity.BOTTOM).apply { setMargins(dp(14), 0, dp(14), dp(2)) })
        outer.addView(miniWrap, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(6), dp(12), dp(7)) })
        tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = roundBg(col(R.color.card), 28, col(R.color.stroke))
            elevation = dp(7).toFloat()
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        tabLabels.forEachIndexed { i, t ->
            tabBar.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(5), dp(2), dp(5))
                tag = i
                isClickable = true
                isFocusable = true
                val icon = ImageView(this@MainActivity).apply {
                    setImageResource(tabIcons[i])
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(dp(10), dp(7), dp(10), dp(7))
                    background = roundBg(col(R.color.icbg), 18)
                    layoutParams = LinearLayout.LayoutParams(dp(46), dp(36))
                }
                addView(icon)
                addView(TextView(this@MainActivity).apply {
                    text = t
                    textSize = 11.5f
                    gravity = Gravity.CENTER
                    maxLines = 1
                    setPadding(0, dp(3), 0, 0)
                })
                setOnClickListener { showTab(i) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        outer.addView(tabBar, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(10), dp(5), dp(10), dp(7))
        })
        return outer
    }

    fun showTab(i: Int) {
        tab = i
        for (k in 0 until tabBar.childCount) (tabBar.getChildAt(k) as LinearLayout).apply {
            val on = k == i
            (getChildAt(0) as ImageView).apply {
                setColorFilter(if (on) android.graphics.Color.WHITE else col(R.color.muted))
                background = if (on) roundBg(col(R.color.accent), 18) else null
            }
            (getChildAt(1) as TextView).apply {
                setTextColor(if (on) col(R.color.accent) else col(R.color.muted))
                setTypeface(null, if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            }
        }
        val v = tabViews[i] ?: when (i) { 0 -> buildHomeTab(); 1 -> buildMusicTab(); 2 -> buildPodcastTab(); else -> buildRadioTab() }.also { tabViews[i] = it }
        val base = stack.firstOrNull()?.view as? FrameLayout ?: return
        // le schede già aperte restano attaccate (una sopra l'altra): la Musica non si stacca mai
        if (v.parent !== base) { (v.parent as? android.view.ViewGroup)?.removeView(v); base.addView(v, FrameLayout.LayoutParams(-1, -1)) }
        cover(v); v.bringToFront(); base.requestLayout(); base.invalidate()
        stack.first().refresh?.invoke()
    }

    // ======================= avvio =======================

    fun themeChoice() = getSharedPreferences("ascolta", MODE_PRIVATE).getInt("theme", 0)
    private fun themeMode() = when (themeChoice()) { 1 -> AppCompatDelegate.MODE_NIGHT_NO; 2 -> AppCompatDelegate.MODE_NIGHT_YES; else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM }
    fun setThemeChoice(v: Int) {
        getSharedPreferences("ascolta", MODE_PRIVATE).edit().putInt("theme", v).apply()
        AppCompatDelegate.setDefaultNightMode(themeMode())
        recreate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppCompatDelegate.setDefaultNightMode(themeMode())
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 29) window.decorView.isForceDarkAllowed = false
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        val lightSystemBars = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) != android.content.res.Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = lightSystemBars
            isAppearanceLightNavigationBars = lightSystemBars
        }
        val chrome = buildChrome()
        ViewCompat.setOnApplyWindowInsetsListener(chrome) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(0, safe.top, 0, maxOf(safe.bottom, ime.bottom))
            insets
        }
        setContentView(chrome)
        ViewCompat.requestApplyInsets(chrome)
        val base = Scr(FrameLayout(this))
        base.refresh = { when (tab) { 0 -> refreshHome?.invoke(); 1 -> refreshMusic?.invoke(); 2 -> refreshPodcasts?.invoke(); 3 -> refreshRadio?.invoke() } }
        push(base)
        showTab(0)
        connect()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (stack.lastOrNull()?.back?.invoke() == true) return
                if (stack.size > 1) { pop(); return }
                if (tab == 1 && musicWeb?.canGoBack() == true) { musicWeb?.goBack(); return }
                if (tab != 0) { showTab(0); return }
                finish()
            }
        })
        Updater.schedule(this)   // controllo aggiornamenti ogni 12 ore (se l'avviso è acceso)
        handleIntent(intent)
        showNewsAfterUpdate()
    }

    override fun onNewIntent(intent: Intent?) { super.onNewIntent(intent); handleIntent(intent) }

    override fun onDestroy() {
        MusicService.onCommand = null
        MusicService.dismiss(this)
        main.removeCallbacksAndMessages(null)
        ctl?.removeListener(playerListener)
        ctl?.release()
        musicWeb?.let { runCatching { (it.parent as? android.view.ViewGroup)?.removeView(it); it.destroy() } }
        super.onDestroy()
    }

    // ---------- la pagina di YouTube Music ----------
    fun musicWebView(): WebView = musicWeb ?: run {
        // si riparte da dove eri rimasto, non dalla home (mai pagine di accesso/consenso)
        val resume = MusicStore.resume(this)
        val initial = resume?.url?.takeIf { MusicLinks.isRestorable(it) } ?: YT_MUSIC_HOME
        musicUrl = initial
        MusicService.onCommand = { cmd, value -> runOnUiThread { musicCommand(cmd, value) } }
        createMusicWebView(this, initial, MusicWebCallbacks(
            onState = { st ->
                val was = webState.playing
                webState = st
                if (st.url.isNotBlank()) musicUrl = st.url
                if (st.playing && !was) { active = "web"; ctl?.pause(); AudioStore.setLast(this, "music"); ensureNotificationPermission() }
                if (active == null && st.has) active = "web"
                if (active == "web") {
                    MusicService.update(this, st)
                    // ripresa e cronologia locale: si scrive al cambio brano e ogni tanto per la posizione
                    val now = System.currentTimeMillis()
                    if (st.has && MusicLinks.isRestorable(st.url) && (st.playing || now - lastResumeSave > 10_000)) {
                        if (now - lastResumeSave > 3_000) {
                            lastResumeSave = now
                            MusicStore.saveResume(this, MusicResume(st.url, st.title, st.artist, st.art.ifBlank { null }, st.posMs, st.durMs, now))
                        }
                        val recentKey = st.title + "|" + st.url
                        if (st.playing && recentKey != lastRecentKey) {
                            lastRecentKey = recentKey
                            MusicStore.addRecent(this, MusicRecent(st.title, st.artist, st.url, st.art.ifBlank { null }, now))
                        }
                    }
                }
                updateMini(); onPlayerTick?.invoke()
            },
            onAd = { e ->
                MusicStore.addAd(this, e)
                refreshMusic?.invoke()
            },
            openExternal = { url -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
            onPageStarted = { url ->
                musicErrorUrl = null
                if (MusicLinks.isRestorable(url)) musicUrl = url
                refreshMusic?.invoke()
            },
            onPageFinished = { url ->
                if (MusicLinks.isRestorable(url)) {
                    musicUrl = url
                    val old = MusicStore.resume(this)
                    MusicStore.saveResume(this, (old ?: MusicResume()).copy(url = url, at = System.currentTimeMillis()))
                }
                refreshMusic?.invoke()
            },
            onProgress = { p ->
                musicProgress = p
                refreshMusic?.invoke()
            },
            onError = { url ->
                musicErrorUrl = url
                musicProgress = 100
                refreshMusic?.invoke()
            }
        )).also { musicWeb = it; fixDayNight() }
    }

    /** Creating a WebView resets the screen to the phone's theme (a known Android bug): this puts back the theme chosen in the app,
     *  otherwise with the light theme on a dark phone the cards drawn afterwards come out dark. */
    fun fixDayNight() {
        val want = when (themeChoice()) { 1 -> android.content.res.Configuration.UI_MODE_NIGHT_NO; 2 -> android.content.res.Configuration.UI_MODE_NIGHT_YES; else -> return }
        val mask = android.content.res.Configuration.UI_MODE_NIGHT_MASK
        for (res in listOf(resources, applicationContext.resources)) {
            val cfg = android.content.res.Configuration(res.configuration)
            if (cfg.uiMode and mask != want) {
                cfg.uiMode = (cfg.uiMode and mask.inv()) or want
                @Suppress("DEPRECATION") res.updateConfiguration(cfg, res.displayMetrics)
            }
        }
    }

    override fun onResume() { super.onResume(); fixDayNight() }

    fun openUrl(url: String) { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { toast("Non riesco ad aprire il link") } }

    private fun handleIntent(i: Intent?) {
        i ?: return
        // un link music.youtube.com (o un watch di YouTube) ricevuto da fuori si apre qui dentro
        if (i.action == Intent.ACTION_VIEW && i.data != null) {
            val target = MusicLinks.normalize(i.data.toString())
            if (target != null) { i.data = null; openMusicUrl(target); return }
        }
        if (i.getBooleanExtra(Updater.EXTRA_UPDATE, false)) { i.removeExtra(Updater.EXTRA_UPDATE); checkForUpdate(manual = true); return }
        when (i.getStringExtra("open")) { "player" -> { i.removeExtra("open"); if (nowInfo() != null) openPlayer(); return } }
        val action = i.getStringExtra("action") ?: return
        i.removeExtra("action")
        Selftest.run(this, action)
    }

    companion object {
        const val GREEN = 0xFF16A34A.toInt()
    }
}
