package dev.konzumik.mobstraw

import android.Manifest
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import dev.konzumik.mobstraw.coda.CodaMode
import dev.konzumik.mobstraw.coda.MiniViz
import dev.konzumik.mobstraw.coda.Palette
import dev.konzumik.mobstraw.data.Extra
import dev.konzumik.mobstraw.data.Library
import dev.konzumik.mobstraw.data.MusicScanner
import dev.konzumik.mobstraw.data.Playlist
import dev.konzumik.mobstraw.data.PlaylistStore
import dev.konzumik.mobstraw.data.SyncInfo
import dev.konzumik.mobstraw.data.Track
import dev.konzumik.mobstraw.lyrics.Lyrics
import dev.konzumik.mobstraw.lyrics.LyricsRepo
import dev.konzumik.mobstraw.player.LastSession
import dev.konzumik.mobstraw.player.PlaybackService
import dev.konzumik.mobstraw.player.toMediaItem
import dev.konzumik.mobstraw.ui.Covers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class Tab(@param:StringRes val title: Int, @param:DrawableRes val icon: Int) {
    Context(R.string.tab_context, R.drawable.strawberry),
    Library(R.string.tab_collection, R.drawable.library_music),
    Queue(R.string.tab_queue, R.drawable.footsteps),
    Playlists(R.string.tab_playlists, R.drawable.view_media_playlist),
    Files(R.string.tab_files, R.drawable.document_open),
    Coda(R.string.tab_coda, R.drawable.view_media_visualization),
}

/** Background of the playlist, like Strawberry's Settings → Appearance → Background image. */
enum class ListBackground(@param:StringRes val title: Int) {
    Strawberry(R.string.background_strawberry),
    Cover(R.string.background_cover),
    Custom(R.string.background_custom),
    None(R.string.background_none),
}

/** Where the app's colours come from; the layout, icons and the strawberry stay Strawberry's either way. */
enum class ThemeSource(@param:StringRes val title: Int) {
    Strawberry(R.string.theme_strawberry),
    System(R.string.theme_wallpaper),
    Cover(R.string.theme_cover),
    Custom(R.string.theme_custom),
}

/** Background under custom colours. */
enum class ThemeBg(@param:StringRes val title: Int) {
    Tint(R.string.theme_bg_tinted),
    Neutral(R.string.theme_bg_gray),
    Black(R.string.theme_bg_black),
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val context get() = getApplication<Application>()
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val backgroundFile = File(app.filesDir, "background.jpg")

    private inline fun <reified E : Enum<E>> pref(key: String, default: E): E =
        runCatching { enumValueOf<E>(prefs.getString(key, default.name)!!) }.getOrDefault(default)

    var hasPermission by mutableStateOf(false); private set
    var library by mutableStateOf(Library(emptyList())); private set
    var playlists by mutableStateOf<List<Playlist>>(emptyList()); private set
    var extras by mutableStateOf<Map<Long, Extra>>(emptyMap()); private set
    var sync by mutableStateOf<SyncInfo?>(null); private set

    var tab by mutableStateOf(Tab.Playlists)
    var viewPl by mutableIntStateOf(0)
    /** Playlist the player is walking through; -1 when playback started from Collection or Files. */
    var playingPl by mutableIntStateOf(prefs.getInt("playingPl", -1)); private set
    var filesPath by mutableStateOf(listOf("Music"))
    var showSync by mutableStateOf(false)
    var showSettings by mutableStateOf(false)

    // settings, kept between launches
    private var codaModeState by mutableStateOf(pref("codaMode", CodaMode.Bars))
    var codaMode: CodaMode
        get() = codaModeState
        set(v) {
            if (v == codaModeState) return
            codaModeState = v
            prefs.edit { putString("codaMode", v.name) }
        }
    var miniViz by mutableStateOf(pref("miniViz", MiniViz.Strawberry)); private set
    var listBackground by mutableStateOf(pref("background", ListBackground.Strawberry)); private set
    var backgroundAlpha by mutableFloatStateOf(prefs.getFloat("backgroundAlpha", 0.1f)); private set
    var codaLyrics by mutableStateOf(prefs.getBoolean("codaLyrics", true)); private set
    var customBackground by mutableStateOf<ImageBitmap?>(null); private set
    var themeSource by mutableStateOf(pref("theme", ThemeSource.Strawberry)); private set
    /** ARGB of the custom accent. */
    var themeAccent by mutableIntStateOf(prefs.getInt("themeAccent", DEFAULT_ACCENT)); private set
    var themeBg by mutableStateOf(pref("themeBg", ThemeBg.Tint)); private set

    /** Cover of the playing track and the palette Coda and the analyzer paint with. */
    var cover by mutableStateOf<ImageBitmap?>(null); private set
    var palette by mutableStateOf(Palette.fallback()); private set
    private var paletteFor: Long? = null
    private var coverJob: Job? = null
    /** Which screen's search field should take focus (set by the search button, cleared once focused). */
    var searchFocus by mutableStateOf<Tab?>(null); private set
    /** Filter of the open playlist, like the filter box in Strawberry's playlist toolbar; kept across tabs. */
    var playlistFilter by mutableStateOf("")
    /** In portrait the filter row shows only after the search button; in landscape it is always in the toolbar. */
    var playlistFilterOpen by mutableStateOf(false)
    var toastText by mutableStateOf<String?>(null); private set

    /** Strawberry-style queue: these play next, then the playlist carries on. */
    val queue = mutableStateListOf<Long>()

    var currentId by mutableStateOf<Long?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var positionMs by mutableLongStateOf(0L); private set
    var durationMs by mutableLongStateOf(0L); private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_ALL); private set
    var shuffle by mutableStateOf(false); private set

    val currentTrack: Track? get() = currentId?.let { library.byId[it] }

    var lyrics by mutableStateOf<Lyrics?>(null); private set
    var lyricsLoading by mutableStateOf(false); private set
    private var lyricsFor: Long? = null
    private var lyricsJob: Job? = null

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var scanJob: Job? = null
    private var firstLoad = true
    private var toastJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = pull(player)

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem?.mediaId?.toLongOrNull() == queue.firstOrNull()) queue.removeAt(0)
        }
    }

    init {
        viewModelScope.launch {
            customBackground = withContext(Dispatchers.IO) {
                backgroundFile.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
            }
        }
        viewModelScope.launch {
            while (isActive) {
                controller?.let { c ->
                    positionMs = c.currentPosition.coerceAtLeast(0)
                    durationMs = c.duration.takeIf { it > 0 } ?: (currentTrack?.durationMs ?: 0)
                }
                delay(250)
            }
        }
    }

    fun refresh() {
        hasPermission = ContextCompat.checkSelfPermission(context, AUDIO_PERMISSION) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) return
        connect()
        if (scanJob?.isActive == true) return
        scanJob = viewModelScope.launch {
            val (lib, store) = withContext(Dispatchers.IO) {
                val json = PlaylistStore.read(context)
                val lib = Library(PlaylistStore.withStrawberryTags(MusicScanner.scan(context), json), str(R.string.unknown_artist))
                lib to PlaylistStore.load(lib, json, str(R.string.all_music))
            }
            library = lib
            playlists = store.playlists
            extras = store.extras
            sync = store.info
            if (firstLoad) {
                firstLoad = false
                viewPl = playlists.indexOfFirst { it.trackIds.isNotEmpty() }.coerceAtLeast(0)
            }
            viewPl = viewPl.coerceIn(0, (playlists.size - 1).coerceAtLeast(0))
            lyricsFor = null // tags or .lrc files may have changed with the sync
            loadLyrics()
            loadCover()
        }
    }

    private fun loadCover() {
        val t = currentTrack ?: return
        if (paletteFor == t.id) return
        paletteFor = t.id
        coverJob?.cancel()
        coverJob = viewModelScope.launch {
            val bmp = Covers.load(context, t, 512)
            cover = bmp
            // no cover (or nothing usable in it): colours of its own, seeded by the album so the whole album matches
            val seed = (t.albumArtist.ifBlank { t.artist } + "|" + t.album.ifBlank { t.title }).lowercase().hashCode().toLong()
            palette = bmp?.let { withContext(Dispatchers.Default) { runCatching { Palette.extract(it.asAndroidBitmap()) }.getOrNull() } }
                ?: Palette.random(seed)
        }
    }

    fun cycleMiniViz() {
        val all = MiniViz.entries
        updateMiniViz(all[(miniViz.ordinal + 1) % all.size])
        toast(str(R.string.toast_visualizer, str(miniViz.title)))
    }

    fun updateMiniViz(v: MiniViz) {
        miniViz = v
        prefs.edit { putString("miniViz", v.name) }
    }

    fun updateBackground(b: ListBackground) {
        listBackground = b
        prefs.edit { putString("background", b.name) }
    }

    fun updateBackgroundAlpha(a: Float) {
        backgroundAlpha = a
        prefs.edit { putFloat("backgroundAlpha", a) }
    }

    fun updateCodaLyrics(on: Boolean) {
        codaLyrics = on
        prefs.edit { putBoolean("codaLyrics", on) }
    }

    fun updateTheme(s: ThemeSource) {
        themeSource = s
        prefs.edit { putString("theme", s.name) }
    }

    fun updateThemeAccent(argb: Int) {
        themeAccent = argb
        prefs.edit { putInt("themeAccent", argb) }
    }

    fun updateThemeBg(b: ThemeBg) {
        themeBg = b
        prefs.edit { putString("themeBg", b.name) }
    }

    /** Copies the picked picture into the app (downscaled, upright), so it stays after the gallery forgets the grant. */
    fun setCustomBackground(uri: Uri) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                runCatching {
                    val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                            var sample = 1
                            while (maxOf(info.size.width, info.size.height) / (sample * 2) >= 1600) sample *= 2
                            decoder.setTargetSampleSize(sample)
                        }
                    } else {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                        var sample = 1
                        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1600) sample *= 2
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                    }
                    b?.also { bitmap -> backgroundFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
                }.getOrNull()
            }
            if (bmp == null) return@launch toast(str(R.string.toast_bad_image))
            customBackground = bmp.asImageBitmap()
            updateBackground(ListBackground.Custom)
        }
    }

    private fun loadLyrics() {
        val t = currentTrack ?: return
        if (lyricsFor == t.id) return
        lyricsFor = t.id
        lyrics = null
        lyricsJob?.cancel()
        lyricsJob = viewModelScope.launch {
            lyricsLoading = true
            lyrics = LyricsRepo.load(context, t, extras[t.id])
            lyricsLoading = false
        }
    }

    /** Playback position right now, for lyrics: the controller extrapolates between session updates. */
    fun livePositionMs(): Long = controller?.currentPosition?.coerceAtLeast(0) ?: positionMs

    private fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            controller = future.get().also {
                it.addListener(listener)
                pull(it)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun pull(p: Player) {
        currentId = p.currentMediaItem?.mediaId?.toLongOrNull()
        isPlaying = p.isPlaying
        repeatMode = p.repeatMode
        shuffle = p.shuffleModeEnabled
        positionMs = p.currentPosition.coerceAtLeast(0)
        loadLyrics()
        loadCover()
    }

    private fun mediaItem(t: Track) = t.toMediaItem()

    fun playList(ids: List<Long>, index: Int, fromPlaylist: Int) {
        val c = controller ?: return toast(str(R.string.toast_player_starting))
        val items = ids.mapNotNull { library.byId[it] }.map(::mediaItem)
        if (items.isEmpty()) return
        val start = index.coerceIn(items.indices)
        playingPl = fromPlaylist
        prefs.edit { putInt("playingPl", fromPlaylist) }
        c.setMediaItems(items, start, 0)
        if (queue.isNotEmpty()) c.addMediaItems(start + 1, queue.mapNotNull { library.byId[it] }.map(::mediaItem))
        c.prepare()
        c.play()
    }

    fun enqueue(id: Long) {
        val t = library.byId[id] ?: return
        val c = controller
        if (c == null || c.mediaItemCount == 0) return playList(listOf(id), 0, -1)
        c.addMediaItem(c.currentMediaItemIndex + 1 + queue.size, mediaItem(t))
        queue += id
        toast(str(R.string.toast_queued, t.title))
    }

    fun playQueued(i: Int) {
        val c = controller ?: return
        val target = c.currentMediaItemIndex + 1 + i
        repeat(i) { queue.removeAt(0) } // the target itself leaves the queue in onMediaItemTransition
        c.seekTo(target, 0)
        c.play()
    }

    fun clearQueue() {
        val c = controller ?: return
        val start = c.currentMediaItemIndex + 1
        c.removeMediaItems(start, (start + queue.size).coerceAtMost(c.mediaItemCount))
        queue.clear()
        toast(str(R.string.toast_queue_cleared))
    }

    fun togglePlay() {
        val c = controller ?: return
        when {
            // the service puts the last session back by itself; play() also asks it to, if it isn't there yet
            c.mediaItemCount == 0 && LastSession.exists(context) -> c.play()
            c.mediaItemCount == 0 -> playlists.getOrNull(viewPl)?.takeIf { it.trackIds.isNotEmpty() }?.let { playList(it.trackIds, 0, viewPl) }
            c.isPlaying -> c.pause()
            else -> {
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
                if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
                c.play()
            }
        }
    }

    fun stop() {
        controller?.run {
            pause()
            seekTo(0)
        }
    }

    fun next() = controller?.seekToNext()

    fun previous() = controller?.seekToPrevious()

    fun seek(ms: Long) {
        controller?.seekTo(ms)
        positionMs = ms
    }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        toast(
            str(
                when (c.repeatMode) {
                    Player.REPEAT_MODE_ALL -> R.string.toast_repeat_playlist
                    Player.REPEAT_MODE_ONE -> R.string.toast_repeat_track
                    else -> R.string.toast_repeat_off
                },
            ),
        )
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
        toast(str(if (c.shuffleModeEnabled) R.string.toast_shuffle_on else R.string.toast_shuffle_off))
    }

    /** In the playlists the search filters the open list, everywhere else it opens the library. */
    fun requestSearch() {
        if (tab == Tab.Playlists) playlistFilterOpen = true else tab = Tab.Library
        searchFocus = tab
    }

    fun searchFocused() {
        searchFocus = null
    }

    fun closePlaylistFilter() {
        playlistFilter = ""
        playlistFilterOpen = false
    }

    private fun str(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    fun toast(text: String) {
        toastText = text
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(1700)
            toastText = null
        }
    }

    override fun onCleared() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
    }

    companion object {
        /** First custom accent: a violet, so picking Custom visibly changes something. */
        const val DEFAULT_ACCENT = 0xFF7C4DDB.toInt()

        /** Android 13 split storage access per media type; older versions only know the generic one. */
        val AUDIO_PERMISSION =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
    }
}
