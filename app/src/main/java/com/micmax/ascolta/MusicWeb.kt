package com.micmax.ascolta

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject

const val YT_MUSIC_HOME = "https://music.youtube.com/"

/**
 * Quello che la pagina di YouTube Music sta suonando (lo riferisce lo script).
 * liked/shuffle/repeat sono null quando dalla pagina non si leggono: niente stati finti.
 */
data class WebState(
    val playing: Boolean = false, val title: String = "", val artist: String = "", val art: String = "",
    val posMs: Long = 0, val durMs: Long = 0, val url: String = "", val videoId: String = "",
    val liked: Boolean? = null, val shuffle: Boolean? = null, val repeat: String? = null
) {
    val has get() = title.isNotBlank()
}

/** I richiami della pagina verso l'app: stato, annuncio saltato, caricamento, errori. */
class MusicWebCallbacks(
    val onState: (WebState) -> Unit,
    val onAd: (AdEvent) -> Unit,
    val openExternal: (String) -> Unit,
    val onPageStarted: (url: String) -> Unit,
    val onPageFinished: (url: String) -> Unit,
    val onProgress: (Int) -> Unit,
    val onError: (url: String) -> Unit
)

object MusicWeb {
    val ORIGINS = setOf("https://music.youtube.com", "https://www.youtube.com", "https://m.youtube.com", "https://youtube.com")
    const val BRIDGE = "AsBridge"

    /** Dentro la pagina restano YouTube Music e l'accesso a Google; qualsiasi altro indirizzo si apre nel browser. */
    fun isMusicPageHost(url: String?): Boolean {
        val u = runCatching { java.net.URI(url ?: return false) }.getOrNull() ?: return false
        val host = u.host?.lowercase() ?: return false
        val path = u.path.orEmpty()
        return host == "music.youtube.com" || host == "accounts.google.com" || host == "accounts.youtube.com" ||
            host == "consent.youtube.com" || host == "consent.google.com" || host == "www.youtube.com" && path.startsWith("/signin")
    }

    /** Da «{"t":"state",…}» a [WebState]; null per qualsiasi altro messaggio. */
    fun parseState(message: String?): WebState? {
        val m = runCatching { JSONObject(message ?: return null) }.getOrNull() ?: return null
        if (m.optString("t") != "state") return null
        fun flag(name: String): Boolean? = if (m.has(name) && !m.isNull(name)) m.optBoolean(name) else null
        return WebState(
            playing = m.optBoolean("playing"), title = m.optString("title"), artist = m.optString("artist"),
            art = m.optString("art"), posMs = m.optLong("pos"), durMs = m.optLong("dur"),
            url = m.optString("url"), videoId = m.optString("vid"),
            liked = flag("liked"), shuffle = flag("shuffle"),
            repeat = m.optString("repeat").ifBlank { null }
        )
    }

    /** Da «{"t":"ad",…}» a [AdEvent] (diagnostica del salto pubblicità); null per altro. */
    fun parseAd(message: String?): AdEvent? {
        val m = runCatching { JSONObject(message ?: return null) }.getOrNull() ?: return null
        if (m.optString("t") != "ad") return null
        return AdEvent(
            savedSec = m.optLong("saved").coerceAtLeast(0),
            signal = m.optString("signal").ifBlank { "?" },
            durationSec = m.optLong("dur").coerceAtLeast(0)
        )
    }

    /**
     * I comandi che il lettore manda alla pagina: play, pause, toggle, next, prev, seek (millisecondi),
     * like, shuffle, repeat, queue, radio, volume (0-100).
     */
    fun command(cmd: String, value: Long = 0) = "window.__asCmd && window.__asCmd('$cmd', $value);"

    /** Lo script che gira dentro YouTube Music: audio in background, salto delle pubblicità, stato per il lettore. */
    val SCRIPT = """
(function () {
  if (window.__asYT) return; window.__asYT = true;
  var bridge = window.$BRIDGE;
  function post(o) { try { if (bridge) bridge.postMessage(JSON.stringify(o)); } catch (e) {} }

  // la pagina non si vede mai «nascosta»: così l'audio non si ferma con lo schermo spento
  try {
    Object.defineProperty(document, 'hidden', { get: function () { return false; } });
    Object.defineProperty(document, 'visibilityState', { get: function () { return 'visible'; } });
    Object.defineProperty(document, 'webkitHidden', { get: function () { return false; } });
  } catch (e) {}
  ['visibilitychange', 'webkitvisibilitychange', 'pagehide', 'blur'].forEach(function (ev) {
    window.addEventListener(ev, function (e) { e.stopImmediatePropagation(); }, true);
    document.addEventListener(ev, function (e) { e.stopImmediatePropagation(); }, true);
  });

  // pulizia: annunci grafici, inviti a Premium e a installare l'app. Regole separate:
  // se un selettore non piace al browser, cade solo la sua regola e non tutto il foglio.
  var cssRules = [
    '.ytp-ad-overlay-container,.ytp-ad-image-overlay,ytm-promoted-sparkles-web-renderer,ytm-companion-ad-renderer,ytm-promoted-video-renderer,ad-slot-renderer,ytd-ad-slot-renderer,#player-ads,#masthead-ad{display:none!important}',
    'ytmusic-mealbar-promo-renderer,ytm-mealbar-promo-renderer,ytmusic-banner-promo-renderer,ytm-banner-promo-renderer{display:none!important}',
    'ytmusic-app-install-banner-renderer,ytm-app-install-banner-renderer,.ytmusic-app-install-banner{display:none!important}',
    // tocchi facili: niente ritardo/zoom al doppio tocco, bersagli più grandi
    '*{-webkit-tap-highlight-color:transparent}',
    'html,body{touch-action:manipulation}',
    'button,[role="button"],a{min-height:44px}'
  ];
  function addCss() {
    if (document.getElementById('as-css')) return;
    var s = document.createElement('style'); s.id = 'as-css'; s.textContent = cssRules.join('\n');
    (document.head || document.documentElement).appendChild(s);
  }
  addCss(); document.addEventListener('DOMContentLoaded', addCss);

  function player() { return document.getElementById('movie_player') || document.querySelector('.html5-video-player'); }
  function video() { var p = player(); return (p && p.querySelector('video')) || document.querySelector('video'); }
  function visible(e) {
    if (!e) return false;
    try {
      var r = e.getClientRects();
      if (!r || r.length === 0) return false;
      var st = window.getComputedStyle(e);
      return st.display !== 'none' && st.visibility !== 'hidden';
    } catch (err) { return false; }
  }
  function firstVisible(sel, root) {
    var list = (root || document).querySelectorAll(sel);
    for (var i = 0; i < list.length; i++) if (visible(list[i])) return list[i];
    return null;
  }
  function click(sel) { var b = firstVisible(sel) || document.querySelector(sel); if (b) { b.click(); return true; } return false; }
  function labelOf(e) { return ((e && (e.getAttribute('aria-label') || e.getAttribute('title') || e.textContent)) || '').replace(/\s+/g, ' ').trim(); }
  // un pulsante cercato per la sua etichetta (italiano e inglese), più stabile delle classi
  function byLabel(words, root) {
    var list = (root || document).querySelectorAll('button,[role="button"]');
    for (var i = 0; i < list.length; i++) {
      if (!visible(list[i])) continue;
      var lab = labelOf(list[i]).toLowerCase();
      for (var k = 0; k < words.length; k++) if (lab.indexOf(words[k]) >= 0) return list[i];
    }
    return null;
  }

  // ================= pubblicità =================
  // Si lascia caricare l'annuncio e lo si salta (muto, avanti veloce, «Salta»):
  // bloccare le richieste di rete rende il lettore fragile e attira i controlli anti-adblock.
  var SKIP_SEL = '.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button,.ytp-ad-skip-button-container button,' +
    'button[class*="ad-skip"],button[class*="skip-ad"],ytm-skip-ad-button button,.ytp-skip-ad-button-container button';
  function skipButton() {
    var b = firstVisible(SKIP_SEL);
    if (b) return b;
    // per etichetta: «Salta annuncio», «Salta pubblicità», «Skip ad», «Skip Ads»
    return byLabel(['salta annuncio', 'salta pubblicit', 'skip ad', 'skip ads'], player() || document);
  }
  // il segnale che dice «c'è un annuncio che interrompe»: solo segnali forti.
  // Overlay e modulo annuncio NON contano: possono essere presenti e visibili anche
  // durante la canzone (contenitori già pronti, riquadri companion) e usarli farebbe
  // scattare muto e salto alla fine sul brano stesso: parte e si ferma subito.
  function adSignal() {
    var p = player();
    if (p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting'))) return 'classe-lettore';
    if (p && p.getAdState) { try { if (p.getAdState() === 1) return 'api-lettore'; } catch (e) {} }
    if (skipButton()) return 'pulsante-salta';
    return '';
  }

  var inAd = false, savedMuted = false, savedRate = 1;
  var adVideo = null, adDur = 0, adStart = 0, adSeeked = false, adJumpSaved = -1, adSignal0 = '', adMaxPos = 0;
  function applyAdState(v) {
    if (!v) return;
    if (!v.muted) v.muted = true;
    try { if (v.playbackRate !== 16) v.playbackRate = 16; } catch (e) {}
  }
  function restoreVideo(v) {
    if (!v) return;
    try { v.muted = savedMuted; } catch (e) {}
    try { v.playbackRate = savedRate; } catch (e) {}
  }
  function beginAd(v, signal) {
    inAd = true; adVideo = v; adStart = Date.now(); adSeeked = false; adJumpSaved = -1; adMaxPos = 0;
    adDur = (v && isFinite(v.duration)) ? v.duration : 0;
    adSignal0 = signal;
    if (v) { savedMuted = v.muted; savedRate = v.playbackRate || 1; }
  }
  function endAd(v) {
    // tempo risparmiato stimato: se siamo saltati, quello che restava; altrimenti la durata
    // meno il tempo reale passato in annuncio (a 16x scorre molto più in fretta)
    var elapsed = (Date.now() - adStart) / 1000;
    var saved = adJumpSaved >= 0 ? adJumpSaved : Math.max(0, adDur - elapsed);
    post({ t: 'ad', saved: Math.round(saved), dur: Math.round(adDur), signal: adSignal0 || '?' });
    inAd = false; adSeeked = false; adJumpSaved = -1; adDur = 0;
    restoreVideo(adVideo);
    if (v && v !== adVideo) restoreVideo(v);
    adVideo = null;
  }
  function adCheck() {
    var v = video();
    var signal = adSignal();
    if (!signal) { if (inAd) endAd(v); return false; }
    if (!inAd) beginAd(v, signal);
    // doppia pubblicità: un nuovo annuncio dentro lo stesso blocco (durata diversa e ripartito da capo,
    // oppure elemento video sostituito). Si chiude il conto del primo e si ricomincia puliti,
    // tenendo muto e velocità originali salvati all'inizio del blocco.
    var dur = (v && isFinite(v.duration)) ? v.duration : 0;
    var pos = v ? (v.currentTime || 0) : 0;
    if (inAd && adStart && (adSeeked || Date.now() - adStart > 800) && dur > 0 && adDur > 0 &&
        Math.abs(dur - adDur) > 1 && pos < 2 && adMaxPos > 2) {
      var keepMuted = savedMuted, keepRate = savedRate;
      endAd(v);
      beginAd(v, signal);
      savedMuted = keepMuted; savedRate = keepRate;
    }
    if (v && adVideo && v !== adVideo) { restoreVideo(adVideo); adVideo = v; }
    if (dur > 0 && adDur === 0) adDur = dur;
    if (pos > adMaxPos) adMaxPos = pos;
    applyAdState(v);
    // prima il pulsante «Salta» appena compare…
    var b = skipButton();
    if (b) {
      if (adJumpSaved < 0 && dur > 0) adJumpSaved = Math.max(0, dur - pos);
      adSignal0 = 'pulsante-salta';
      try { b.click(); } catch (e) {}
      return true;
    }
    // …altrimenti un solo salto alla fine per annuncio: ripeterlo a ogni controllo
    // può far ripartire il buffering. Se il salto viene ignorato (annuncio non saltabile)
    // restano muto e avanti veloce.
    if (!adSeeked && v && dur > 0 && pos < dur - 0.5) {
      adSeeked = true;
      adJumpSaved = Math.max(0, dur - pos);
      try { v.currentTime = dur - 0.1; } catch (e) {}
    }
    return true;
  }
  // appena il lettore segna una pubblicità si salta subito, senza aspettare il controllo periodico.
  // Lettore ed elemento video si sorvegliano separatamente: se YouTube sostituisce il <video>
  // dentro lo stesso lettore, i listener vanno riattaccati al nuovo elemento.
  var watchedPlayer = null, watchedVideo = null;
  function watchPlayer() {
    var p = player(), v = video();
    if (p && p !== watchedPlayer && window.MutationObserver) {
      watchedPlayer = p;
      try { new MutationObserver(function () { try { adCheck(); } catch (e) {} }).observe(p, { attributes: true, attributeFilter: ['class'] }); } catch (e) {}
    }
    if (v && v !== watchedVideo) {
      watchedVideo = v;
      ['loadedmetadata', 'playing', 'durationchange', 'ended'].forEach(function (ev) {
        v.addEventListener(ev, function () { try { adCheck(); } catch (e) {} });
      });
    }
  }

  // «Sei ancora lì?» e inviti a Premium: si chiudono da soli
  var lastNag = 0;
  function nagCheck() {
    var now = Date.now(); if (now - lastNag < 1500) return;
    var still = document.querySelector('ytmusic-you-there-renderer button, ytmusic-you-there-renderer [role="button"],' +
      'yt-confirm-dialog-renderer #confirm-button button, yt-confirm-dialog-renderer #confirm-button, ytm-confirm-dialog-renderer .confirm-button button');
    if (still && visible(still)) { lastNag = now; still.click(); var v = video(); if (v && v.paused) { try { v.play(); } catch (e) {} } return; }
    var promo = document.querySelector('ytmusic-mealbar-promo-renderer #dismiss-button button, ytm-mealbar-promo-renderer .mealbar-promo-dismiss-button button,' +
      'ytmusic-upsell-dialog-renderer #dismiss-button button, ytm-upsell-dialog-renderer .upsell-dialog-dismiss-button button,' +
      'ytmusic-banner-promo-renderer #dismiss-button button, ytm-banner-promo-renderer .dismiss-button button');
    if (promo && visible(promo)) { lastNag = now; promo.click(); }
  }

  function txt(sel, root) { try { var e = (root || document).querySelector(sel); return e ? (e.textContent || '').replace(/\s+/g, ' ').trim() : ''; } catch (e) { return ''; } }
  function cleanTitle(s) { return (s || '').replace(/\s*[|\-–]\s*YouTube Music\s*$/i, '').replace(/^YouTube Music$/i, '').trim(); }
  function videoId() { var m = location.search.match(/[?&]v=([\w-]{11})/); return m ? m[1] : ''; }
  function meta() {
    var t = '', a = '', art = '';
    try {
      var m = navigator.mediaSession && navigator.mediaSession.metadata;
      if (m) { t = m.title || ''; a = m.artist || ''; var im = m.artwork || []; if (im.length) art = im[im.length - 1].src || ''; }
    } catch (e) {}
    var bar = document.querySelector('ytmusic-player-bar');
    if (!t) t = txt('.title', bar) || txt('.song-title') || txt('.title.ytmusic-player-bar');
    if (!a) { var by = txt('.byline', bar) || txt('.subtitle .byline', bar) || txt('.byline.ytmusic-player-bar') || txt('.subtitle'); if (by) a = by.split(/\s[•·]\s/)[0].trim(); }
    if (!art) { try { var img = document.querySelector('ytmusic-player-bar img.image, ytmusic-player-bar #thumbnail img, ytmusic-player-bar img'); if (img && img.src && img.src.indexOf('http') === 0) art = img.src; } catch (e) {} }
    if (!t) t = cleanTitle(document.title);
    var id = videoId();
    if (!art && id) art = 'https://i.ytimg.com/vi/' + id + '/hqdefault.jpg';
    return { t: cleanTitle(t), a: a, art: art };
  }
  // stato dei comandi del lettore, se la pagina lo espone (aria-pressed / classi / etichette)
  function pressed(e) {
    if (!e) return null;
    var p = e.getAttribute('aria-pressed');
    if (p === 'true') return true;
    if (p === 'false') return false;
    if (e.classList && (e.classList.contains('active') || e.classList.contains('iron-selected'))) return true;
    return null;
  }
  function likeButton() {
    var bar = document.querySelector('ytmusic-player-bar');
    var b = firstVisible('ytmusic-like-button-renderer #button-shape-like button, ytmusic-like-button-renderer .like button', bar || document);
    if (b) return b;
    // per etichetta, ma mai il «Non mi piace» / «Dislike» che contiene le stesse parole
    var list = (bar || document).querySelectorAll('button,[role="button"]');
    for (var i = 0; i < list.length; i++) {
      if (!visible(list[i])) continue;
      var lab = labelOf(list[i]).toLowerCase();
      if (lab.indexOf('non mi piace') >= 0 || lab.indexOf('dislike') >= 0) continue;
      if (lab.indexOf('mi piace') >= 0 || lab === 'like' || lab.indexOf('like ') === 0) return list[i];
    }
    return null;
  }
  function shuffleButton() {
    var bar = document.querySelector('ytmusic-player-bar');
    return firstVisible('.shuffle button, ytmusic-player-bar .shuffle', bar || document) ||
      byLabel(['casuale', 'shuffle'], bar || document);
  }
  function repeatButton() {
    var bar = document.querySelector('ytmusic-player-bar');
    return firstVisible('.repeat button, ytmusic-player-bar .repeat', bar || document) ||
      byLabel(['ripeti', 'repeat'], bar || document);
  }
  function repeatState() {
    var b = repeatButton(); if (!b) return null;
    var lab = labelOf(b).toLowerCase();
    if (lab.indexOf('uno') >= 0 || lab.indexOf('one') >= 0 || lab.indexOf('singolo') >= 0) return 'one';
    if (lab.indexOf('tutti') >= 0 || lab.indexOf('all') >= 0) return 'all';
    var p = pressed(b);
    if (p === false) return 'off';
    if (p === true) return 'all';
    return null;
  }
  var last = '';
  function report() {
    var v = video(); if (!v) return;
    var m = meta();
    var playing = !v.paused && !v.ended && v.readyState > 2;
    var o = { t: 'state', playing: playing, title: m.t, artist: m.a, art: m.art,
      pos: Math.round((v.currentTime || 0) * 1000), dur: isFinite(v.duration) ? Math.round(v.duration * 1000) : 0,
      url: location.href, vid: videoId(), liked: pressed(likeButton()), shuffle: pressed(shuffleButton()), repeat: repeatState() };
    var s = JSON.stringify(o);
    if (s !== last) { last = s; post(o); }
  }

  function clickBtn(b) { if (b) { try { b.click(); return true; } catch (e) {} } return false; }
  window.__asCmd = function (c, val) {
    var v = video();
    if (c === 'play') { if (v) try { v.play(); } catch (e) {} }
    else if (c === 'pause') { if (v) v.pause(); }
    else if (c === 'toggle') { if (v) { if (v.paused) { try { v.play(); } catch (e) {} } else v.pause(); } }
    else if (c === 'seek') { if (v && !inAd) v.currentTime = val / 1000; }
    else if (c === 'next') { click('ytmusic-player-bar .next-button, .next-button, button[aria-label*="Successiv"], button[aria-label*="Next"]'); }
    else if (c === 'prev') { click('ytmusic-player-bar .previous-button, .previous-button, button[aria-label*="Precedent"], button[aria-label*="Previous"]'); }
    else if (c === 'like') { clickBtn(likeButton()); }
    else if (c === 'shuffle') { clickBtn(shuffleButton()); }
    else if (c === 'repeat') { clickBtn(repeatButton()); }
    else if (c === 'queue') {
      var bar = document.querySelector('ytmusic-player-bar');
      if (!clickBtn(firstVisible('.queue button, ytmusic-player-bar .queue', bar || document)) &&
          !clickBtn(byLabel(['coda', 'queue', 'prossimi brani', 'up next'], bar || document)))
        click('ytmusic-player-bar .toggle-player-page-button, .toggle-player-page-button');
    }
    else if (c === 'radio') {
      // dal menu del brano: «Avvia radio» / «Start radio» (l'app ha anche la via diretta con l'URL)
      var bar2 = document.querySelector('ytmusic-player-bar');
      if (clickBtn(byLabel(['altre azioni', 'more actions', 'altre opzioni', 'more'], bar2 || document))) {
        setTimeout(function () { clickBtn(byLabel(['avvia radio', 'start radio', 'radio'])); }, 450);
      }
    }
    else if (c === 'volume') { if (v) try { v.volume = Math.max(0, Math.min(100, val)) / 100; } catch (e) {} }
    setTimeout(function () { try { if (!inAd) report(); } catch (e) {} }, 350);
  };

  // controllo rapido solo durante l'annuncio (100 ms), tranquillo altrimenti (500 ms).
  // Durante la pubblicità non si riferisce lo stato: nel lettore restano titolo e copertina della canzone.
  function loop() {
    var ad = false;
    try { watchPlayer(); ad = adCheck(); nagCheck(); if (!ad) report(); } catch (e) {}
    setTimeout(loop, ad ? 100 : 500);
  }
  loop();
})();
""".trimIndent()
}

/** La pagina di YouTube Music: una sola, tenuta viva (così la musica non si ferma quando cambi scheda). */
@SuppressLint("SetJavaScriptEnabled")
fun createMusicWebView(c: Context, initialUrl: String, cb: MusicWebCallbacks): WebView {
    val w = WebView(c)
    w.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        mediaPlaybackRequiresUserGesture = false
        userAgentString = android.webkit.WebSettings.getDefaultUserAgent(c)
        // layout da telefono vero: niente pagina desktop rimpicciolita, bersagli grandi da toccare
        loadWithOverviewMode = false; useWideViewPort = false
        setSupportZoom(true); builtInZoomControls = false; displayZoomControls = false
        textZoom = 110
    }
    CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
    w.isFocusable = true; w.isFocusableInTouchMode = true
    w.setOnTouchListener { v, e ->
        // il tocco va alla pagina: nessun genitore deve rubarlo per scorrere
        v.parent?.requestDisallowInterceptTouchEvent(true)
        if (e.action == android.view.MotionEvent.ACTION_DOWN && !v.hasFocus()) v.requestFocus()
        false
    }
    w.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url.toString()
            if (!u.startsWith("http") || MusicWeb.isMusicPageHost(u)) return false
            if (!request.isForMainFrame) return false
            cb.openExternal(u); return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            cb.onProgress(5)
            url?.let(cb.onPageStarted)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            // senza lo script all'avvio della pagina (vecchi Android) lo si inietta qui
            if (!androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) view.evaluateJavascript(MusicWeb.SCRIPT, null)
            cb.onProgress(100)
            url?.let(cb.onPageFinished)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            // solo la pagina principale: un'immagine o uno script mancante non deve coprire tutto
            if (request.isForMainFrame) cb.onError(request.url.toString())
        }
    }
    w.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) { cb.onProgress(newProgress) }
    }
    if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT))
        runCatching { androidx.webkit.WebViewCompat.addDocumentStartJavaScript(w, MusicWeb.SCRIPT, MusicWeb.ORIGINS) }
    if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.WEB_MESSAGE_LISTENER)) runCatching {
        androidx.webkit.WebViewCompat.addWebMessageListener(w, MusicWeb.BRIDGE, MusicWeb.ORIGINS) { _, message, _, isMainFrame, _ ->
            if (!isMainFrame) return@addWebMessageListener
            val data = message.data ?: return@addWebMessageListener
            MusicWeb.parseState(data)?.let(cb.onState) ?: MusicWeb.parseAd(data)?.let(cb.onAd)
        }
    }
    w.loadUrl(initialUrl.takeIf { MusicLinks.isRestorable(it) } ?: YT_MUSIC_HOME)
    return w
}
