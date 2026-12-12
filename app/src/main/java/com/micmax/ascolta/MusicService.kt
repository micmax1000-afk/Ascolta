package com.micmax.ascolta

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * La musica di YouTube Music fuori dalla pagina: notifica, schermata di blocco, tasti delle
 * cuffie e Bluetooth, audio focus e pausa quando si staccano le cuffie.
 * La pagina web resta nell'attività: questo servizio le fa da telecomando e da vetrina.
 * Podcast e radio restano nel loro servizio (PlaybackService/media3, anche per Android Auto):
 * quando parte uno dei due, l'altro si ferma e la sua notifica sparisce.
 */
class MusicService : Service() {
    private var session: MediaSession? = null
    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnGain = false
    private var ducked = false
    private var foreground = false
    private var pendingFgs = true   // partito come foreground service: la prima notifica va mostrata così
    private var artUrl: String? = null
    private var art: Bitmap? = null
    private var lastShownKey = ""
    private var lastShownAt = 0L
    private val io = Executors.newSingleThreadExecutor()

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && state.playing) command("pause")
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { resumeOnGain = false; if (state.playing) command("pause"); abandonFocus() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { resumeOnGain = state.playing; if (state.playing) command("pause") }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { ducked = true; command("duck", 1) }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (ducked) { ducked = false; command("duck", 0) }
                if (resumeOnGain) { resumeOnGain = false; command("play") }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Musica", NotificationManager.IMPORTANCE_LOW).apply {
            description = "YouTube Music in riproduzione"
            setShowBadge(false)
        })
        session = MediaSession(this, "AscoltaMusica").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { command("play") }
                override fun onPause() { command("pause") }
                override fun onStop() { command("pause"); dismiss() }
                override fun onSkipToNext() { command("next") }
                override fun onSkipToPrevious() { command("prev") }
                override fun onSeekTo(pos: Long) { command("seek", pos) }
            })
            isActive = true
        }
        registerReceiver(noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        refresh()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CMD -> command(intent.getStringExtra("cmd") ?: return START_STICKY)
            ACTION_DISMISS -> { dismiss(); return START_NOT_STICKY }
            else -> refresh()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!state.playing) dismiss()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(noisy) }
        abandonFocus()
        session?.isActive = false
        session?.release()
        session = null
        io.shutdownNow()
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun command(cmd: String, value: Long = 0) {
        // il comando va alla pagina web nell'attività; se l'attività non c'è più, niente da comandare
        val handler = onCommand
        if (handler == null) { dismiss(); return }
        handler(cmd, value)
    }

    private fun requestFocus() {
        val am = getSystemService(AudioManager::class.java)
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener(focusListener)
            .setWillPauseWhenDucked(false)
            .build().also { focusRequest = it }
        runCatching { am.requestAudioFocus(req) }
    }

    private fun abandonFocus() {
        val req = focusRequest ?: return
        runCatching { getSystemService(AudioManager::class.java).abandonAudioFocusRequest(req) }
    }

    /** Dalla pagina arrivano stati ogni mezzo secondo: si ridisegna solo se cambia qualcosa di visibile. */
    fun refreshThrottled() {
        val s = state
        val key = s.title + "|" + s.artist + "|" + s.playing + "|" + s.art + "|" + (art != null)
        val now = System.currentTimeMillis()
        if (key == lastShownKey && now - lastShownAt < 10_000) return
        lastShownKey = key; lastShownAt = now
        refresh()
    }

    /** Ridisegna notifica e sessione con l'ultimo stato riferito dalla pagina. */
    fun refresh() {
        val s = state
        if (!s.has && !s.playing) { dismiss(); return }
        if (s.playing) requestFocus()
        session?.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, s.title.ifBlank { "YouTube Music" })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist.ifBlank { "YouTube Music" })
            .putString(MediaMetadata.METADATA_KEY_ALBUM, "YouTube Music")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, s.durMs)
            .apply { art?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
            .build())
        session?.setPlaybackState(PlaybackState.Builder()
            .setState(if (s.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, s.posMs, if (s.playing) 1f else 0f)
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP)
            .build())
        loadArt(s.art)
        val notif = buildNotification(s)
        if (s.playing) {
            startFg(notif)
        } else {
            // in pausa la notifica resta per riprendere dalle cuffie, ma si può chiudere con un gesto
            if (pendingFgs) startFg(notif)
            if (foreground) { stopForeground(STOP_FOREGROUND_DETACH); foreground = false }
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notif)
        }
        pendingFgs = false
    }

    private fun startFg(notif: Notification) {
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTIF_ID, notif)
        foreground = true
    }

    private fun loadArt(url: String) {
        if (url.isBlank() || url == artUrl) return
        artUrl = url
        io.execute {
            val b = runCatching {
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 15000
                c.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: return@execute
            art = b
            android.os.Handler(mainLooper).post { if (artUrl == url) refresh() }
        }
    }

    private fun actionIntent(cmd: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code,
        Intent(this, MusicService::class.java).setAction(ACTION_CMD).putExtra("cmd", cmd),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun buildNotification(s: WebState): Notification {
        val open = PendingIntent.getActivity(
            this, 10,
            Intent(this, MainActivity::class.java).putExtra("open", "player").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val dismiss = PendingIntent.getService(
            this, 11, Intent(this, MusicService::class.java).setAction(ACTION_DISMISS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun action(icon: Int, title: String, cmd: String, code: Int) =
            Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), title, actionIntent(cmd, code)).build()
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(s.title.ifBlank { "YouTube Music" })
            .setContentText(s.artist.ifBlank { "YouTube Music" })
            .setLargeIcon(art)
            .setContentIntent(open)
            .setDeleteIntent(dismiss)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(s.playing)
            .addAction(action(R.drawable.ic_prev, "Precedente", "prev", 1))
            .addAction(action(if (s.playing) R.drawable.ic_pause else R.drawable.ic_play, if (s.playing) "Pausa" else "Avvia", "toggle", 2))
            .addAction(action(R.drawable.ic_next, "Successivo", "next", 3))
            .setStyle(Notification.MediaStyle()
                .setMediaSession(session?.sessionToken)
                .setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun dismiss() {
        abandonFocus()
        if (pendingFgs) { runCatching { startFg(buildNotification(state)) }; pendingFgs = false }
        if (foreground) { stopForeground(STOP_FOREGROUND_REMOVE); foreground = false }
        getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
        stopSelf()
    }

    companion object {
        private const val CHANNEL = "musica"
        private const val NOTIF_ID = 42
        private const val ACTION_CMD = "com.micmax.ascolta.MUSIC_CMD"
        private const val ACTION_DISMISS = "com.micmax.ascolta.MUSIC_DISMISS"

        @Volatile private var instance: MusicService? = null
        @Volatile private var state: WebState = WebState()
        /** Chi esegue i comandi nella pagina web: lo imposta l'attività finché è viva. */
        @Volatile var onCommand: ((String, Long) -> Unit)? = null

        /** L'attività riferisce ogni nuovo stato della pagina: il servizio parte solo se c'è musica. */
        fun update(c: Context, s: WebState) {
            state = s
            val inst = instance
            if (inst != null) inst.refreshThrottled()
            else if (s.playing) runCatching { ContextCompat.startForegroundService(c, Intent(c, MusicService::class.java)) }
        }

        /** Via la notifica della musica (parte podcast/radio, o l'attività si chiude). */
        fun dismiss(c: Context) {
            state = WebState()
            val inst = instance
            if (inst != null) inst.dismiss() else runCatching { c.stopService(Intent(c, MusicService::class.java)) }
        }
    }
}
