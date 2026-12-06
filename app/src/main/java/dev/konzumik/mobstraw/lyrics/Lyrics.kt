package dev.konzumik.mobstraw.lyrics

import android.content.Context
import android.util.Log
import dev.konzumik.mobstraw.data.Extra
import dev.konzumik.mobstraw.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.math.abs

data class LyricLine(val timeMs: Long, val text: String)

/** [Lyrics.source] of lyrics from a .lrc file next to the track; the UI shows it translated. */
const val LRC_FILE = ".lrc"

data class Lyrics(
    /** Timed lines; empty when only plain text is known. */
    val lines: List<LyricLine>,
    val plain: String?,
    val source: String,
    val instrumental: Boolean = false,
) {
    val synced: Boolean get() = lines.isNotEmpty()

    /** Index of the line being sung at [ms], or -1 before the first one. */
    fun indexAt(ms: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= ms) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }
}

/** LRC: "[mm:ss.xx]line", several stamps per line allowed, [offset:±ms], enhanced <mm:ss.xx> word stamps dropped. */
object Lrc {
    private val stamp = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val offset = Regex("""\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val word = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

    fun parse(text: String): List<LyricLine> {
        val shift = offset.find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val out = ArrayList<LyricLine>()
        for (raw in text.lineSequence()) {
            var rest = raw.trim()
            val times = ArrayList<Long>()
            while (true) {
                val m = stamp.find(rest)?.takeIf { it.range.first == 0 } ?: break
                val (min, sec, frac) = m.destructured
                val ms = when (frac.length) {
                    0 -> 0
                    1 -> frac.toInt() * 100
                    2 -> frac.toInt() * 10
                    else -> frac.toInt()
                }
                times += min.toLong() * 60_000 + sec.toLong() * 1000 + ms
                rest = rest.substring(m.range.last + 1)
            }
            val line = rest.replace(word, "").trim()
            for (t in times) out += LyricLine((t - shift).coerceAtLeast(0), line)
        }
        return out.sortedBy { it.timeMs }
    }
}

/** lrclib.net: an open lyrics database made for players; no key, but it asks for an honest User-Agent. */
private object LrcLib {
    private const val BASE = "https://lrclib.net/api"
    private const val USER_AGENT = "MobileStrawberry (https://github.com/konzumik/mobile-strawberry)"
    /** Synced lyrics from a different cut of the song would drift, so the length has to match closely. */
    private const val SYNCED_TOLERANCE_S = 3.0
    private const val PLAIN_TOLERANCE_S = 10.0

    suspend fun find(t: Track): Lyrics? {
        val seconds = t.durationMs / 1000.0
        // get-cached looks only in LRCLIB's own database and answers fast; plain /get also queries outside
        // sources and is the first thing to return 503 when the server is busy. A miss there just means: search.
        if (t.album.isNotBlank() && seconds > 0) {
            runCatching {
                get("/get-cached?" + query("artist_name" to t.artist, "track_name" to t.title, "album_name" to t.album, "duration" to seconds.toInt().toString()))
            }.getOrNull()
                ?.let { pick(listOf(JSONObject(it)), seconds) }
                ?.let { return it }
        }
        val found = get("/search?" + query("track_name" to t.title, "artist_name" to t.artist)) ?: return null
        val list = JSONArray(found)
        return pick((0 until list.length()).map { list.getJSONObject(it) }, seconds)
    }

    private fun pick(results: List<JSONObject>, seconds: Double): Lyrics? {
        fun off(o: JSONObject) = if (seconds > 0) abs(o.optDouble("duration", 0.0) - seconds) else 0.0
        val sorted = results.sortedBy(::off)
        sorted.firstOrNull { off(it) <= SYNCED_TOLERANCE_S && it.optString("syncedLyrics").isNotBlank() }?.let {
            val lines = Lrc.parse(it.getString("syncedLyrics"))
            if (lines.isNotEmpty()) return Lyrics(lines, it.optString("plainLyrics").ifBlank { null }, "LRCLIB")
        }
        sorted.firstOrNull { off(it) <= SYNCED_TOLERANCE_S && it.optBoolean("instrumental") }?.let {
            return Lyrics(emptyList(), null, "LRCLIB", instrumental = true)
        }
        sorted.firstOrNull { off(it) <= PLAIN_TOLERANCE_S && it.optString("plainLyrics").isNotBlank() }?.let {
            return Lyrics(emptyList(), it.getString("plainLyrics"), "LRCLIB")
        }
        return null
    }

    private fun query(vararg p: Pair<String, String>) = p.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }

    /** Body on 200, null on 404; retries when the server says it's busy. */
    private suspend fun get(path: String): String? {
        var wait = 1500L
        repeat(3) { attempt ->
            val c = URL(BASE + path).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.setRequestProperty("User-Agent", USER_AGENT)
                when (val code = c.responseCode) {
                    200 -> return c.inputStream.bufferedReader().use { it.readText() }
                    404 -> return null
                    429, 502, 503, 504 -> if (attempt == 2) throw IOException("LRCLIB $code")
                    else -> throw IOException("LRCLIB $code")
                }
            } finally {
                c.disconnect()
            }
            delay(wait)
            wait *= 2
        }
        return null
    }
}

/**
 * Where lyrics come from, best first: an .lrc file next to the track on the PC, synced lyrics from Strawberry,
 * synced from LRCLIB, then plain text from Strawberry or LRCLIB. Whatever LRCLIB returns is kept on the phone,
 * so it works offline afterwards; a miss is remembered for a few days.
 */
object LyricsRepo {
    private const val TAG = "StrawberryLyrics"
    private const val RETRY_MISS_MS = 3L * 24 * 3600 * 1000

    suspend fun load(context: Context, t: Track, extra: Extra?): Lyrics? = withContext(Dispatchers.IO) {
        extra?.lrc?.let { Lrc.parse(it) }?.takeIf { it.isNotEmpty() }?.let { return@withContext Lyrics(it, null, LRC_FILE) }
        val fromStrawberry = extra?.lyrics?.let { text ->
            val lines = Lrc.parse(text)
            if (lines.isNotEmpty()) Lyrics(lines, null, "Strawberry") else Lyrics(emptyList(), text, "Strawberry")
        }
        if (fromStrawberry?.synced == true) return@withContext fromStrawberry
        val online = when (val c = cached(context, t)) {
            is Cached.Hit -> c.lyrics
            Cached.Miss -> null
            null -> runCatching { LrcLib.find(t) }.fold(
                onSuccess = {
                    Log.i(TAG, "LRCLIB ${if (it == null) "nothing" else if (it.synced) "synced" else "plain"}: ${t.artist} – ${t.title}")
                    store(context, t, it)
                    it
                },
                onFailure = {
                    Log.w(TAG, "LRCLIB failed for ${t.artist} – ${t.title}", it)
                    null // offline or the server is down: try again next time
                },
            )
        }
        when {
            online?.synced == true || online?.instrumental == true -> online
            fromStrawberry != null -> fromStrawberry
            else -> online
        }
    }

    private fun file(context: Context, t: Track): File {
        val key = "${t.artist}|${t.title}|${t.album}|${t.durationMs / 1000}".lowercase()
        val hash = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(File(context.filesDir, "lyrics").apply { mkdirs() }, "$hash.json")
    }

    private sealed interface Cached {
        data class Hit(val lyrics: Lyrics) : Cached

        /** LRCLIB recently had nothing; don't ask again yet. */
        data object Miss : Cached
    }

    /** null when nothing is cached or a remembered miss has expired. */
    private fun cached(context: Context, t: Track): Cached? {
        val f = file(context, t)
        if (!f.exists()) return null
        val o = runCatching { JSONObject(f.readText()) }.getOrNull() ?: return null
        if (o.optBoolean("miss")) return if (System.currentTimeMillis() - o.optLong("at") > RETRY_MISS_MS) null else Cached.Miss
        val lines = Lrc.parse(o.optString("lrc"))
        return Cached.Hit(Lyrics(lines, o.optString("plain").ifBlank { null }, o.optString("source", "LRCLIB"), o.optBoolean("instrumental")))
    }

    private fun store(context: Context, t: Track, l: Lyrics?) {
        val o = JSONObject().put("at", System.currentTimeMillis())
        if (l == null) {
            o.put("miss", true)
        } else {
            o.put("source", l.source).put("instrumental", l.instrumental).put("plain", l.plain ?: "")
                .put("lrc", l.lines.joinToString("\n") { "[%02d:%02d.%02d]%s".format(it.timeMs / 60000, it.timeMs / 1000 % 60, it.timeMs / 10 % 100, it.text) })
        }
        runCatching { file(context, t).writeText(o.toString()) }
    }
}
