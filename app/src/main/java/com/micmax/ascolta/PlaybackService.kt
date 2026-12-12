package com.micmax.ascolta

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.concurrent.Executors

/**
 * Podcasts and radio in the background, with the media notification and headset controls.
 * È anche il servizio che Android Auto interroga per mostrare e far partire i contenuti
 * sullo schermo dell'auto (MediaLibraryService): podcast e radio, non la pagina web
 * di YouTube Music, che in auto non può andare.
 */
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibraryService.MediaLibrarySession? = null
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newCachedThreadPool()
    private val searchResults = java.util.concurrent.ConcurrentHashMap<String, List<MediaItem>>()

    private val saver = object : Runnable {
        override fun run() {
            session?.player?.let { savePosition(it) }
            handler.postDelayed(this, 15_000)
        }
    }

    private var exo: ExoPlayer? = null
    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        if (key == "skipSilence") exo?.skipSilenceEnabled = p.getBoolean(key, false)
    }

    /** Ends the episode early when the podcast has an «outro» to skip. */
    private val outroCheck = object : Runnable {
        override fun run() {
            val p = exo ?: return
            val outro = p.currentMediaItem?.mediaMetadata?.extras?.getInt("outroSec", 0) ?: 0
            if (outro > 0 && p.isPlaying && p.duration > 0 && p.duration - p.currentPosition <= outro * 1000L) {
                p.currentMediaItem?.mediaId?.let { AudioStore.markFinished(this@PlaybackService, it) }
                if (!playNextInQueue(p)) p.pause()
            }
            handler.postDelayed(this, 1000)
        }
    }

    /** Plays the next queued episode, if any. */
    private fun playNextInQueue(player: Player): Boolean {
        val e = AudioQueue.pop(this) ?: return false
        val repo = AudioRepository(this)
        val uri = if (repo.isDownloaded(e)) Uri.fromFile(repo.localFile(e)).toString() else e.audioUrl
        player.setMediaItem(episodeItem(this, e, uri), PodcastPrefs.startAt(this, e))
        player.setPlaybackSpeed(PodcastPrefs.speed(this, e.feedUrl))
        player.prepare(); player.play()
        AudioStore.addRecent(this, e)
        return true
    }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(15_000)
            .setSeekForwardIncrementMs(30_000)
            .build()
        exo = player
        val audioPrefs = getSharedPreferences("ascolta", MODE_PRIVATE)
        player.skipSilenceEnabled = audioPrefs.getBoolean("skipSilence", false)
        audioPrefs.registerOnSharedPreferenceChangeListener(prefsListener)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                handler.removeCallbacks(saver); handler.removeCallbacks(outroCheck)
                if (isPlaying) { handler.postDelayed(saver, 15_000); handler.postDelayed(outroCheck, 1000) } else savePosition(player)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    player.currentMediaItem?.mediaId?.let { AudioStore.markFinished(this@PlaybackService, it) }
                    playNextInQueue(player)
                }
            }
        })
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra("open", "player")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaLibraryService.MediaLibrarySession.Builder(this, player, CarCallback())
            .setSessionActivity(open).build()
    }

    private fun savePosition(player: Player) {
        val id = player.currentMediaItem?.mediaId ?: return
        if (id.startsWith("radio:") || id.startsWith("music:") || player.isCurrentMediaItemLive) return
        val dur = player.duration.takeIf { it > 0 } ?: return
        AudioStore.savePosition(this, id, player.currentPosition, dur)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibraryService.MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(saver); handler.removeCallbacks(outroCheck)
        io.shutdownNow()
        runCatching { getSharedPreferences("ascolta", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(prefsListener) }
        session?.run {
            savePosition(player)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    // ================= Android Auto: albero dei contenuti =================

    private fun repo() = AudioRepository(this)

    private fun knownEpisodes(): List<Episode> =
        (AudioStore.recent(this) + AudioQueue.list(this) + repo().cachedEpisodes()).distinctBy { it.id }

    private fun lastStation(): RadioStation? = runCatching {
        Gson().fromJson(getSharedPreferences("ascolta", MODE_PRIVATE).getString("last_station", null), RadioStation::class.java)
    }.getOrNull()

    /** Le radio più ascoltate dell'ultima volta, tenute da parte per ritrovarle dall'id. */
    private fun cachedTopStations(): List<RadioStation> = runCatching {
        Gson().fromJson<List<RadioStation>>(
            getSharedPreferences("ascolta", MODE_PRIVATE).getString("car_top_stations", null),
            object : TypeToken<List<RadioStation>>() {}.type
        )
    }.getOrNull().orEmpty().filterNotNull()

    private fun knownStations(): List<RadioStation> =
        (repo().favoriteStations() + listOfNotNull(lastStation()) + cachedTopStations()).distinctBy { it.id }

    private fun episodeBrowseItem(e: Episode): MediaItem {
        val r = repo()
        val uri = if (r.isDownloaded(e)) Uri.fromFile(r.localFile(e)).toString() else e.audioUrl
        return episodeItem(this, e, uri)
    }

    private fun categoryItem(id: String, title: String, subtitle: String? = null, artwork: String? = null): MediaItem {
        val md = MediaMetadata.Builder()
            .setTitle(title).setIsBrowsable(true).setIsPlayable(false)
            .apply {
                subtitle?.let { setSubtitle(it); setArtist(it) }
                artwork?.takeIf { it.startsWith("http") }?.let { setArtworkUri(Uri.parse(it)) }
            }.build()
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(md).build()
    }

    private fun rootChildren(): List<MediaItem> {
        val out = mutableListOf<MediaItem>()
        if (AudioStore.recent(this).isNotEmpty())
            out += categoryItem(CarIds.CONTINUA, "Continua ad ascoltare", "Le puntate iniziate di recente")
        if (AudioQueue.list(this).isNotEmpty())
            out += categoryItem(CarIds.CODA, "Coda", "«Ascolta dopo»")
        if (repo().subscriptions().isNotEmpty())
            out += categoryItem(CarIds.PODCAST, "Podcast seguiti")
        if (repo().favoriteStations().isNotEmpty())
            out += categoryItem(CarIds.RADIO_PREFERITE, "Radio preferite")
        out += categoryItem(CarIds.RADIO_TOP, "Radio più ascoltate", "Le radio italiane più ascoltate")
        return out
    }

    /** Figli di una categoria; può scaricare da internet, quindi va chiamata fuori dal thread principale. */
    private fun childrenOf(parentId: String): List<MediaItem> = when {
        parentId == CarIds.ROOT -> rootChildren()
        parentId == CarIds.CONTINUA -> AudioStore.recent(this).map { episodeBrowseItem(it) }
        parentId == CarIds.CODA -> AudioQueue.list(this).map { episodeBrowseItem(it) }
        parentId == CarIds.PODCAST -> repo().subscriptions()
            .sortedBy { it.title.lowercase() }
            .map { categoryItem(CarIds.feed(it.feedUrl), it.title, it.author.ifBlank { null }, it.artwork) }
        parentId == CarIds.RADIO_PREFERITE -> repo().favoriteStations().map { stationItem(it) }
        parentId == CarIds.RADIO_TOP -> {
            val stations = repo().nationalStations().take(50)
            if (stations.isNotEmpty()) getSharedPreferences("ascolta", MODE_PRIVATE).edit()
                .putString("car_top_stations", Gson().toJson(stations)).apply()
            stations.ifEmpty { cachedTopStations() }.map { stationItem(it) }
        }
        CarIds.feedUrl(parentId) != null -> {
            val feed = CarIds.feedUrl(parentId)!!
            val cached = repo().cachedEpisodes().filter { it.feedUrl == feed }
            val eps = cached.ifEmpty { runCatching { repo().episodes(feed) }.getOrDefault(emptyList()) }
            eps.sortedByDescending { it.time }.take(50).map { episodeBrowseItem(it) }
        }
        else -> emptyList()
    }

    private fun itemById(id: String): MediaItem? = when {
        id == CarIds.ROOT -> categoryItem(CarIds.ROOT, "Ascolta")
        CarIds.isCategory(id) -> rootChildren().firstOrNull { it.mediaId == id }
            ?: CarIds.feedUrl(id)?.let { feed ->
                repo().subscriptions().firstOrNull { it.feedUrl == feed }
                    ?.let { categoryItem(id, it.title, it.author.ifBlank { null }, it.artwork) }
            }
        id.startsWith("radio:") -> knownStations().firstOrNull { "radio:" + it.id == id }?.let { stationItem(it) }
        else -> knownEpisodes().firstOrNull { it.id == id }?.let { episodeBrowseItem(it) }
    }

    private fun <T> page(list: List<T>, page: Int, pageSize: Int): List<T> {
        if (pageSize <= 0) return emptyList()
        val from = page.toLong() * pageSize.toLong()
        if (from >= list.size) return emptyList()
        return list.drop(from.toInt()).take(pageSize)
    }

    /** Cerca tra puntate, podcast seguiti e radio (anche in rete, per le radio non salvate). */
    private fun searchItems(query: String): List<MediaItem> {
        val episodes = knownEpisodes()
            .filter { CarSearch.matches(query, it.title, it.podcastTitle) }
            .sortedByDescending { CarSearch.score(query, it.title) + CarSearch.score(query, it.podcastTitle) / 2 }
            .take(20).map { episodeBrowseItem(it) }
        val podcasts = repo().subscriptions()
            .filter { CarSearch.matches(query, it.title, it.author) }
            .take(10).map { categoryItem(CarIds.feed(it.feedUrl), it.title, it.author.ifBlank { null }, it.artwork) }
        val localStations = knownStations().filter { CarSearch.matches(query, it.name, it.tags) }
        val stations = (localStations + runCatching { repo().searchStations(query) }.getOrDefault(emptyList()))
            .distinctBy { it.id }
            .sortedByDescending { CarSearch.score(query, it.name) }
            .take(20)
        if (stations.isNotEmpty()) getSharedPreferences("ascolta", MODE_PRIVATE).edit()
            .putString("car_top_stations", Gson().toJson((stations + cachedTopStations()).distinctBy { it.id }.take(80))).apply()
        return (episodes + stations.map { stationItem(it) } + podcasts).distinctBy { it.mediaId }.take(50)
    }

    /**
     * Da un elemento scelto in auto (spesso arriva solo l'id, senza indirizzo)
     * all'elemento vero da riprodurre. [query] è la richiesta a voce, se c'è.
     */
    private fun resolve(item: MediaItem): MediaItem? {
        val query = item.requestMetadata.searchQuery?.takeIf { it.isNotBlank() }
        if (query != null) {
            val found = searchItems(query).firstOrNull { it.mediaMetadata.isPlayable == true }
            if (found != null) return found
        }
        if (item.localConfiguration?.uri != null) return item
        return itemById(item.mediaId)?.takeIf { it.localConfiguration?.uri != null }
    }

    private inner class CarCallback : MediaLibraryService.MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(categoryItem(CarIds.ROOT, "Ascolta"), params))

        override fun onGetChildren(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            io.execute {
                val children = runCatching { childrenOf(parentId) }.getOrDefault(emptyList())
                future.set(LibraryResult.ofItemList(page(children, page, pageSize), params))
            }
            return future
        }

        override fun onGetItem(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val item = runCatching { itemById(mediaId) }.getOrNull()
            return Futures.immediateFuture(
                if (item != null) LibraryResult.ofItem(item, null)
                else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            )
        }

        override fun onSearch(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            io.execute {
                val results = runCatching { searchItems(query) }.getOrDefault(emptyList())
                searchResults[query] = results
                handler.post { runCatching { session.notifySearchResultChanged(browser, query, results.size, params) } }
            }
            return Futures.immediateFuture(LibraryResult.ofVoid(params))
        }

        override fun onGetSearchResult(
            session: MediaLibraryService.MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val cached = searchResults[query]
            if (cached != null)
                return Futures.immediateFuture(LibraryResult.ofItemList(page(cached, page, pageSize), params))
            val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
            io.execute {
                val results = runCatching { searchItems(query) }.getOrDefault(emptyList())
                searchResults[query] = results
                future.set(LibraryResult.ofItemList(page(results, page, pageSize), params))
            }
            return future
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>
        ): ListenableFuture<List<MediaItem>> {
            val future = SettableFuture.create<List<MediaItem>>()
            io.execute {
                future.set(mediaItems.mapNotNull { runCatching { resolve(it) }.getOrNull() }.toList())
            }
            return future
        }

        /**
         * Quando l'auto fa partire qualcosa: ripresa dal punto salvato, velocità del
         * podcast e «continua ad ascoltare» aggiornato, come dal telefono.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val future = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            io.execute {
                val resolved = mediaItems.mapNotNull { runCatching { resolve(it) }.getOrNull() }
                val first = resolved.getOrNull(startIndex.coerceIn(0, maxOf(0, resolved.size - 1)))
                var startAt = startPositionMs
                if (first != null) {
                    val episode = knownEpisodes().firstOrNull { it.id == first.mediaId }
                    val station = knownStations().firstOrNull { "radio:" + it.id == first.mediaId }
                    if (episode != null && startAt == 0L) startAt = PodcastPrefs.startAt(this@PlaybackService, episode)
                    if (controller.packageName != packageName) {
                        if (episode != null) {
                            AudioStore.addRecent(this@PlaybackService, episode)
                            AudioStore.setLast(this@PlaybackService, "podcast")
                        } else if (station != null) {
                            getSharedPreferences("ascolta", MODE_PRIVATE).edit()
                                .putString("last_station", Gson().toJson(station)).apply()
                            AudioStore.setLast(this@PlaybackService, "radio")
                        }
                    }
                    val speed = episode?.let { PodcastPrefs.speed(this@PlaybackService, it.feedUrl) } ?: 1f
                    handler.post { runCatching { exo?.setPlaybackSpeed(speed) } }
                }
                future.set(MediaSession.MediaItemsWithStartPosition(resolved, startIndex, startAt))
            }
            return future
        }

        /** Ripresa con un tocco in auto: l'ultima cosa ascoltata, dal punto salvato. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val station = if (AudioStore.last(this@PlaybackService) == "radio") lastStation() else null
            if (station != null)
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(listOf(stationItem(station)), 0, 0L)
                )
            val episode = AudioStore.recent(this@PlaybackService)
                .firstOrNull { !AudioStore.isFinished(this@PlaybackService, it.id) }
                ?: AudioStore.recent(this@PlaybackService).firstOrNull()
            if (episode != null)
                return Futures.immediateFuture(
                    MediaSession.MediaItemsWithStartPosition(
                        listOf(episodeBrowseItem(episode)), 0, PodcastPrefs.startAt(this@PlaybackService, episode)
                    )
                )
            return Futures.immediateFailedFuture(UnsupportedOperationException("Niente da riprendere"))
        }
    }
}

/** A media item for a podcast episode, carrying the per-podcast «outro» to skip. */
fun episodeItem(c: android.content.Context, e: Episode, uri: String): MediaItem {
    val md = MediaMetadata.Builder()
        .setTitle(e.title).setArtist(e.podcastTitle).setIsPlayable(true).setIsBrowsable(false)
        .setExtras(android.os.Bundle().apply { putInt("outroSec", PodcastPrefs.get(c, e.feedUrl).outroSec); putString("feed", e.feedUrl) })
        .apply { e.artwork?.let { setArtworkUri(Uri.parse(it)) } }
        .build()
    return MediaItem.Builder().setMediaId(e.id).setUri(uri).setMediaMetadata(md).build()
}

/** A media item for a radio station (phone and Android Auto alike). */
fun stationItem(s: RadioStation): MediaItem {
    val md = MediaMetadata.Builder()
        .setTitle(s.name)
        .setArtist(listOf("Radio", s.state).filter { it.isNotBlank() }.joinToString(" · "))
        .setIsPlayable(true).setIsBrowsable(false)
        .apply { s.favicon?.let { setArtworkUri(Uri.parse(it)) } }
        .build()
    return MediaItem.Builder().setMediaId("radio:" + s.id).setUri(s.url).setMediaMetadata(md).build()
}
