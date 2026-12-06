package dev.konzumik.mobstraw.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.nio.charset.Charset
import java.text.Collator
import java.util.Locale

data class Track(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val durationMs: Long,
    val year: Int,
    val trackNo: Int,
    /** MediaStore RELATIVE_PATH without the trailing slash, e.g. "Music/Artist". */
    val folder: String,
    val fileName: String,
    val mime: String,
    val bitrateKbps: Int,
    val size: Long,
) {
    /** Path as Strawberry sees it, relative to the PC music folder: "Artist/x.mp3". */
    val musicPath: String
        get() = when {
            folder == "Music" -> fileName
            folder.startsWith("Music/") -> folder.removePrefix("Music/") + "/" + fileName
            else -> "$folder/$fileName"
        }

    /** File type the way Strawberry names it in the playlist column. */
    val format: String
        get() = when (mime) {
            "audio/mpeg" -> "MPEG"
            "audio/flac" -> "FLAC"
            "audio/mp4", "audio/x-m4a", "audio/aac", "audio/mp4a-latm" -> "MP4 AAC"
            "audio/ogg" -> "OGG"
            "audio/opus" -> "OPUS"
            "audio/x-wav", "audio/wav" -> "WAV"
            else -> mime.substringAfter('/').uppercase()
        }

    val tech: String get() = if (bitrateKbps > 0) "$format $bitrateKbps" else format
}

data class Album(val title: String, val year: Int, val tracks: List<Track>)

data class Artist(val name: String, val albums: List<Album>) {
    val count: Int get() = albums.sumOf { it.tracks.size }
}

class Folder(val name: String) {
    val folders = LinkedHashMap<String, Folder>()
    val tracks = ArrayList<Track>()
    var total = 0
        private set

    fun at(path: List<String>): Folder? = path.fold(this as Folder?) { f, part -> f?.folders?.get(part) }

    private fun finish(): Folder {
        val sorted = folders.values.sortedWith(compareBy(Library.collator) { it.name })
        folders.clear()
        sorted.forEach { folders[it.name] = it.finish() }
        tracks.sortWith(compareBy(Library.collator) { it.fileName })
        total = tracks.size + folders.values.sumOf { it.total }
        return this
    }

    companion object {
        fun build(tracks: List<Track>): Folder {
            val root = Folder("")
            for (t in tracks) {
                var f = root
                t.folder.split('/').filter { it.isNotEmpty() }.forEach { f = f.folders.getOrPut(it) { Folder(it) } }
                f.tracks += t
            }
            return root.finish()
        }
    }
}

/** [unknownArtist] names the group of tracks without any artist tag in [artists]. */
class Library(val tracks: List<Track>, private val unknownArtist: String = "") {
    val byId: Map<Long, Track> = tracks.associateBy { it.id }
    val byPath: Map<String, Track> = tracks.associateBy { it.musicPath.lowercase() }
    val byTitle: Map<String, Track> = tracks.associateBy { key(it.title, it.artist) }

    val artists: List<Artist> by lazy {
        tracks.groupBy { it.albumArtist.ifBlank { it.artist }.ifBlank { unknownArtist } }
            .map { (name, ts) ->
                val albums = ts.groupBy { it.album }.map { (title, at) ->
                    Album(title, at.maxOf { it.year }, at.sortedWith(compareBy<Track> { it.trackNo }.thenBy(collator) { it.title }))
                }
                Artist(name, albums.sortedWith(compareBy<Album> { it.year }.thenBy(collator) { it.title }))
            }
            .sortedWith(compareBy(collator) { it.name })
    }

    val root: Folder by lazy { Folder.build(tracks) }

    val allIds: List<Long> by lazy { tracks.sortedWith(compareBy(collator) { it.musicPath }).map { it.id } }

    companion object {
        val collator: Collator = Collator.getInstance(Locale.forLanguageTag("ru")).apply { strength = Collator.SECONDARY }

        fun key(title: String, artist: String) = title.trim().lowercase() + "|" + artist.trim().lowercase()
    }
}

object MusicScanner {
    fun scan(context: Context): List<Track> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val relativePaths = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val bitrates = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val columns = buildList {
            addAll(
                listOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.YEAR,
                    MediaStore.Audio.Media.TRACK,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.MIME_TYPE,
                    MediaStore.Audio.Media.SIZE,
                ),
            )
            add(if (relativePaths) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA)
            if (bitrates) addAll(listOf(MediaStore.Audio.Media.BITRATE, MediaStore.Audio.Media.ALBUM_ARTIST))
        }.toTypedArray()
        val selection = if (relativePaths) "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE 'Music/%'"
        else "${MediaStore.Audio.Media.IS_MUSIC} != 0 OR ${MediaStore.Audio.Media.DATA} LIKE '%/Music/%'"
        val storageRoot = Environment.getExternalStorageDirectory().path.trimEnd('/') + "/"
        val out = ArrayList<Track>()
        context.contentResolver.query(collection, columns, selection, null, null)?.use { c ->
            fun col(name: String) = c.getColumnIndex(name)
            val id = col(MediaStore.Audio.Media._ID)
            val title = col(MediaStore.Audio.Media.TITLE)
            val artist = col(MediaStore.Audio.Media.ARTIST)
            val album = col(MediaStore.Audio.Media.ALBUM)
            val albumArtist = col(MediaStore.Audio.Media.ALBUM_ARTIST)
            val duration = col(MediaStore.Audio.Media.DURATION)
            val year = col(MediaStore.Audio.Media.YEAR)
            val track = col(MediaStore.Audio.Media.TRACK)
            val name = col(MediaStore.Audio.Media.DISPLAY_NAME)
            val mime = col(MediaStore.Audio.Media.MIME_TYPE)
            val size = col(MediaStore.Audio.Media.SIZE)
            val path = col(if (relativePaths) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA)
            val bitrate = col(MediaStore.Audio.Media.BITRATE)
            fun str(i: Int) = if (i < 0) "" else c.getString(i)?.takeUnless { it == MediaStore.UNKNOWN_STRING }?.let(::fixMojibake) ?: ""
            while (c.moveToNext()) {
                val rowId = c.getLong(id)
                val fileName = str(name)
                val ms = c.getLong(duration)
                val bytes = c.getLong(size)
                out += Track(
                    id = rowId,
                    uri = ContentUris.withAppendedId(collection, rowId),
                    title = str(title).ifBlank { fileName.substringBeforeLast('.') },
                    artist = str(artist),
                    album = str(album),
                    albumArtist = str(albumArtist),
                    durationMs = ms,
                    year = c.getInt(year),
                    trackNo = c.getInt(track) % 1000, // MediaStore packs the disc number into the thousands
                    // Android 10+ gives "Music/Artist/"; older ones only the full path "/storage/emulated/0/Music/Artist/x.mp3".
                    folder = if (relativePaths) str(path).trimEnd('/') else str(path).removePrefix(storageRoot).substringBeforeLast('/', ""),
                    fileName = fileName,
                    mime = str(mime),
                    // Before Android 11 there is no bitrate column; the average from size and length is close enough.
                    bitrateKbps = if (bitrate >= 0) (c.getLong(bitrate) / 1000).toInt() else if (ms > 0) (bytes * 8 / ms).toInt() else 0,
                    size = bytes,
                )
            }
        }
        return out
    }

    /**
     * Android reads some UTF-8 ID3 tags as Windows-1252, so "ШИПЫ" turns into "Ð¨Ð˜Ð¿Ð«".
     * Re-decode such strings when they round-trip cleanly.
     */
    private fun fixMojibake(s: String): String {
        if (s.none { it == 'Ð' || it == 'Ñ' }) return s
        val cp1252 = Charset.forName("windows-1252")
        if (!cp1252.newEncoder().canEncode(s)) return s
        val fixed = s.toByteArray(cp1252).toString(Charsets.UTF_8)
        return if ('\uFFFD' in fixed) s else fixed
    }
}
