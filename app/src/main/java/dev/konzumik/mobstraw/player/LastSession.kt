package dev.konzumik.mobstraw.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import dev.konzumik.mobstraw.data.Library
import dev.konzumik.mobstraw.data.MusicScanner
import dev.konzumik.mobstraw.data.PlaylistStore
import dev.konzumik.mobstraw.data.Track

/** The one place a [Track] becomes a player item, so the app and the restored session carry the same tags. */
fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(uri)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setAlbumArtist(albumArtist)
            .setDurationMs(durationMs.takeIf { it > 0 })
            .build(),
    )
    .build()

/**
 * What was playing when the player last changed: the whole playlist, the track and the position.
 * The service restores it on start, so the widgets, headphones and the app pick up where the music stopped,
 * even after the process was killed.
 */
@OptIn(UnstableApi::class)
object LastSession {
    private const val PREFS = "session"

    fun save(context: Context, p: Player, withPlaylist: Boolean) {
        if (p.mediaItemCount == 0) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            if (withPlaylist) putString("ids", (0 until p.mediaItemCount).joinToString(",") { p.getMediaItemAt(it).mediaId })
            putInt("index", p.currentMediaItemIndex)
            putLong("position", p.currentPosition.coerceAtLeast(0))
            putInt("repeat", p.repeatMode)
            putBoolean("shuffle", p.shuffleModeEnabled)
        }
    }

    fun exists(context: Context) = !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("ids", null).isNullOrEmpty()

    /**
     * Blocking (scans MediaStore), call off the main thread. Tracks deleted or replaced by a sync since are dropped;
     * if the current one is gone the list starts from the top.
     */
    fun load(context: Context): Restored? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getString("ids", null)?.split(',')?.mapNotNull { it.toLongOrNull() }?.takeIf { it.isNotEmpty() } ?: return null
        val index = prefs.getInt("index", 0)
        val lib = Library(PlaylistStore.withStrawberryTags(MusicScanner.scan(context), PlaylistStore.read(context)))
        val current = ids.getOrNull(index)
        val tracks = ids.mapNotNull { lib.byId[it] }
        if (tracks.isEmpty()) return null
        val start = tracks.indexOfFirst { it.id == current }
        return Restored(
            MediaItemsWithStartPosition(
                tracks.map { it.toMediaItem() },
                start.coerceAtLeast(0),
                if (start >= 0) prefs.getLong("position", 0) else 0,
            ),
            prefs.getInt("repeat", Player.REPEAT_MODE_ALL),
            prefs.getBoolean("shuffle", false),
        )
    }

    class Restored(val items: MediaItemsWithStartPosition, val repeat: Int, val shuffle: Boolean)
}
