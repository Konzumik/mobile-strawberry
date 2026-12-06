package dev.konzumik.mobstraw.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Playlist(val name: String, val favorite: Boolean, val trackIds: List<Long>, val total: Int)

/** What Strawberry knows about a track and the phone can't read from MediaStore. */
data class Extra(val plays: Int, val sampleRate: Int, val bitDepth: Int, val lyrics: String?, val lrc: String? = null)

data class SyncInfo(val exported: String, val playlists: Int, val found: Int, val total: Int) {
    /** "2026-10-30T18:40:12" → "30.10 18:40" */
    val short: String
        get() = runCatching { "${exported.substring(8, 10)}.${exported.substring(5, 7)} ${exported.substring(11, 16)}" }.getOrDefault("?")
}

class Store(val playlists: List<Playlist>, val extras: Map<Long, Extra>, val info: SyncInfo?)

/**
 * Reads playlists.json that tools/mobstraw-sync.py exports from Strawberry's database.
 * Items are matched to the phone's files by their path under the PC music folder, then by title and artist.
 */
object PlaylistStore {
    fun read(context: Context): JSONObject? =
        File(context.getExternalFilesDir(null), "playlists.json").takeIf { it.exists() }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }

    /** Strawberry's tags win over the phone's: they are what the PC shows, and Android misreads some encodings. */
    fun withStrawberryTags(tracks: List<Track>, root: JSONObject?): List<Track> {
        val songs = root?.optJSONArray("library") ?: return tracks
        val byPath = HashMap<String, JSONObject>()
        for (i in 0 until songs.length()) songs.getJSONObject(i).let { byPath[it.optString("path").lowercase()] = it }
        return tracks.map { t ->
            val o = byPath[t.musicPath.lowercase()] ?: return@map t
            t.copy(
                title = o.optString("title").ifBlank { t.title },
                artist = o.optString("artist"),
                album = o.optString("album"),
                albumArtist = o.optString("albumartist"),
                year = o.optInt("year").takeIf { it > 0 } ?: t.year,
                trackNo = o.optInt("track").takeIf { it > 0 } ?: t.trackNo,
                bitrateKbps = o.optInt("bitrate").takeIf { it > 0 } ?: t.bitrateKbps,
            )
        }
    }

    /** [allMusic] is the name of the always-present last playlist with every track on the phone. */
    fun load(lib: Library, root: JSONObject?, allMusic: String): Store {
        val all = Playlist(allMusic, false, lib.allIds, lib.allIds.size)
        if (root == null) return Store(listOf(all), emptyMap(), null)

        fun match(o: JSONObject): Track? =
            lib.byPath[o.optString("path").lowercase()] ?: lib.byTitle[Library.key(o.optString("title"), o.optString("artist"))]

        val extras = HashMap<Long, Extra>()
        val songs = root.optJSONArray("library") ?: JSONArray()
        for (i in 0 until songs.length()) {
            val o = songs.getJSONObject(i)
            val t = match(o) ?: continue
            extras[t.id] = Extra(
                o.optInt("plays"), o.optInt("samplerate"), o.optInt("bitdepth"),
                o.optString("lyrics").ifEmpty { null }, o.optString("lrc").ifEmpty { null },
            )
        }

        var found = 0
        var total = 0
        val list = root.optJSONArray("playlists") ?: JSONArray()
        val playlists = (0 until list.length()).map { i ->
            val p = list.getJSONObject(i)
            val items = p.optJSONArray("items") ?: JSONArray()
            val ids = ArrayList<Long>()
            for (j in 0 until items.length()) {
                val o = items.getJSONObject(j)
                if (!o.optBoolean("local", true)) continue // streamed from Spotify, nothing to play offline
                total++
                val t = match(o) ?: continue
                found++
                ids += t.id
            }
            Playlist(p.optString("name"), p.optBoolean("favorite"), ids, items.length())
        }
        return Store(playlists + all, extras, SyncInfo(root.optString("exported"), playlists.size, found, total))
    }
}
