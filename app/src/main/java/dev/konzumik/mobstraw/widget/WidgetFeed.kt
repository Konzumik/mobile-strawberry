package dev.konzumik.mobstraw.widget

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.provider.MediaStore
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import dev.konzumik.mobstraw.R
import dev.konzumik.mobstraw.coda.Lab
import dev.konzumik.mobstraw.coda.Palette
import dev.konzumik.mobstraw.ui.Covers
import java.io.File
import java.util.concurrent.Executors

/**
 * Lives in the playback service: turns player events into [NowPlaying] for the widgets.
 * Cover and palette are worked out once per track on a background thread.
 */
class WidgetFeed(private val context: Context, private val player: Player) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = ContextCompat.getMainExecutor(context)
    private var colorsFor: String? = null
    private var colors: List<Int> = emptyList()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_TIMELINE_CHANGED,
                )
            ) push()
        }
    }

    init {
        player.addListener(listener)
        push()
    }

    fun release() {
        player.removeListener(listener)
        worker.shutdown()
        // The process may stay; the clock in the widget must stop either way.
        Widgets.update(context)
    }

    private fun push() {
        val item = player.currentMediaItem ?: return
        val id = item.mediaId
        val m = item.mediaMetadata
        val title = m.title?.toString().orEmpty()
        val artist = m.artist?.toString().orEmpty()
        val album = m.albumTitle?.toString().orEmpty()
        val albumArtist = m.albumArtist?.toString().orEmpty()
        val state = NowPlaying(
            id = id,
            title = title.ifBlank { context.getString(R.string.untitled) },
            artist = artist,
            album = album,
            durationMs = player.duration.takeIf { it > 0 } ?: (m.durationMs ?: 0),
            positionMs = player.currentPosition.coerceAtLeast(0),
            at = SystemClock.elapsedRealtime(),
            playing = player.isPlaying,
            colors = if (colorsFor == id) colors else emptyList(),
        )
        if (colorsFor == id) {
            Widgets.save(context, state)
            Widgets.update(context)
            return
        }
        colorsFor = id
        val trackId = id.toLongOrNull() ?: return
        // Same seed as the app's MainViewModel, so a track without a cover gets the same colours everywhere.
        val seed = (albumArtist.ifBlank { artist } + "|" + album.ifBlank { title }).lowercase().hashCode().toLong()
        worker.execute {
            val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, trackId)
            val cover = Covers.bitmap(context, uri, 512)
            val file = Widgets.coverFile(context)
            // written aside and renamed, so a widget update meanwhile never reads half a file
            val tmp = File(file.path + ".tmp")
            if (cover != null && runCatching { tmp.outputStream().use { cover.compress(Bitmap.CompressFormat.PNG, 100, it) } }.isSuccess) tmp.renameTo(file)
            else file.delete()
            val palette = cover?.let { runCatching { Palette.extract(it) }.getOrNull() } ?: Palette.random(seed)
            val c = cardColors(palette)
            main.execute {
                if (colorsFor != id) return@execute // the track changed again meanwhile
                colors = c
                push()
            }
        }
    }

    /** [start, end, accent, stops…]: the card's gradient is the palette pushed dark, the play button its brightest colour. */
    private fun cardColors(p: List<Lab>): List<Int> {
        val first = p.first()
        val last = p.last()
        val accent = p.maxBy { it.chroma * 0.6f + it.l }
        return listOf(Widgets.deep(first, 0.34f), Widgets.deep(last, 0.22f), accent.toColor().toArgb()) +
            p.map { it.toColor().toArgb() }
    }
}
