package dev.konzumik.mobstraw.player

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import dev.konzumik.mobstraw.MainActivity
import dev.konzumik.mobstraw.widget.WidgetFeed
import kotlin.concurrent.thread

/** Owns the player, so music keeps going with the screen off and shows up in the notification and on the lock screen. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var feed: WidgetFeed? = null

    /** The last session read back from disk, once; shared by the start-up restore and by play from a widget or headphones. */
    private val restored = SettableFuture.create<LastSession.Restored?>()

    override fun onCreate() {
        super.onCreate()
        running = true
        // The audio sink is wrapped so the Coda visualizer sees exactly what is playing.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? =
                super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)?.let(::TappedAudioSink)
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.repeatMode = Player.REPEAT_MODE_ALL
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(open)
            .setCallback(callback)
            .build()

        feed = WidgetFeed(this, player)
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    )
                ) LastSession.save(this@PlaybackService, player, withPlaylist = events.contains(Player.EVENT_TIMELINE_CHANGED))
            }
        })

        // Put the last playlist back (paused, not prepared) so the app opens on the same track, like Spotify does.
        thread(name = "session-restore") { restored.set(runCatching { LastSession.load(this) }.getOrNull()) }
        restored.addListener({
            val r = restored.get() ?: return@addListener
            if (player.mediaItemCount > 0) return@addListener // something started first (the app or a widget's play)
            apply(player, r)
        }, mainExecutor())
    }

    private fun mainExecutor() = ContextCompat.getMainExecutor(this)

    private fun apply(player: Player, r: LastSession.Restored) {
        player.repeatMode = r.repeat
        player.shuffleModeEnabled = r.shuffle
        player.setMediaItems(r.items.mediaItems, r.items.startIndex, r.items.startPositionMs)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        running = false
        session?.player?.let { LastSession.save(this, it, withPlaylist = false) }
        feed?.release()
        feed = null
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private val callback = object : MediaSession.Callback {
        /** Items arrive from the controller without their URI; rebuild it from the MediaStore id. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
            mediaItems.map { item ->
                if (item.localConfiguration != null) item
                else item.buildUpon()
                    .setUri(ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, item.mediaId.toLong()))
                    .build()
            }.toMutableList(),
        )

        /** Play with an empty player (widget, headphones, system media controls after a reboot): the last session. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> = Futures.transform(
            restored,
            { r ->
                r ?: throw IllegalStateException("nothing to resume")
                if (isForPlayback) {
                    mediaSession.player.repeatMode = r.repeat
                    mediaSession.player.shuffleModeEnabled = r.shuffle
                }
                r.items
            },
            mainExecutor(),
        )

        /** Next/previous from a widget may wake the service before the restore is done: do them once it is. */
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent,
        ): Boolean {
            val player = session.player
            if (player.mediaItemCount > 0 || restored.isDone) return false
            @Suppress("DEPRECATION")
            val key = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)?.takeIf { it.action == KeyEvent.ACTION_DOWN }
                ?: return false
            val skip: (Player) -> Unit = when (key.keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT -> Player::seekToNext
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> Player::seekToPrevious
                else -> return false
            }
            restored.addListener({ if (player.mediaItemCount > 0) skip(player) }, mainExecutor())
            return true
        }
    }

    companion object {
        /** Whether the player exists in this process; a widget's saved "playing" is stale without it. */
        @Volatile
        var running = false
            private set
    }
}
