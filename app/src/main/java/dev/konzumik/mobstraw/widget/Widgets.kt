package dev.konzumik.mobstraw.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.LayoutRes
import androidx.annotation.OptIn
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.edit
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.PlaybackPendingIntentBuilder
import dev.konzumik.mobstraw.MainActivity
import dev.konzumik.mobstraw.R
import dev.konzumik.mobstraw.coda.Lab
import dev.konzumik.mobstraw.player.LastSession
import dev.konzumik.mobstraw.player.PlaybackService
import java.io.File
import kotlin.math.min

/** Strawberry 4×1: cover, title, artist and prev/play/next, like the bar on the desktop player's status line. */
class BarWidget : WidgetProvider()

/** 2×2: the cover filling the widget, the title over it and a play button. */
class CoverWidget : WidgetProvider()

/** 4×2 "Now playing": cover, tags, the Coda palette strip, live time and the controls. */
class AirWidget : WidgetProvider()

open class WidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) = Widgets.update(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) =
        Widgets.update(context)
}

/**
 * What the widgets show. The playback service writes it on every track, play/pause and seek; the widgets only read it,
 * so they still show the last track after the app is gone, like Spotify's.
 */
data class NowPlaying(
    val id: String?,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val positionMs: Long,
    /** [SystemClock.elapsedRealtime] when [positionMs] was taken, so the time can run on in the widget by itself. */
    val at: Long,
    val playing: Boolean,
    /** Coda palette of the cover (ARGB), the same colours the visualizer paints with. */
    val colors: List<Int>,
)

@OptIn(UnstableApi::class)
object Widgets {
    private const val PREFS = "widget"
    private const val COVER = "widget_cover.png"
    private val PROVIDERS = mapOf(
        BarWidget::class.java to R.layout.widget_bar,
        CoverWidget::class.java to R.layout.widget_cover,
        AirWidget::class.java to R.layout.widget_air,
    )

    // Strawberry's own reds for the empty state, from the app's Pal.
    private const val RED_A = 0xFF9A1C25.toInt()
    private const val RED_B = 0xFF5A0D13.toInt()
    private const val ON_RED = 0xFFFFD9DC.toInt()
    private const val INK = 0xFF1A1214.toInt()

    fun coverFile(context: Context) = File(context.filesDir, COVER)

    fun save(context: Context, s: NowPlaying) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
        putString("id", s.id)
        putString("title", s.title)
        putString("artist", s.artist)
        putString("album", s.album)
        putLong("duration", s.durationMs)
        putLong("position", s.positionMs)
        putLong("at", s.at)
        putBoolean("playing", s.playing)
        putString("colors", s.colors.joinToString(","))
    }

    private fun load(context: Context): NowPlaying? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val title = p.getString("title", null) ?: return null
        return NowPlaying(
            p.getString("id", null), title, p.getString("artist", "")!!, p.getString("album", "")!!,
            p.getLong("duration", 0), p.getLong("position", 0), p.getLong("at", 0),
            p.getBoolean("playing", false),
            p.getString("colors", "")!!.split(',').mapNotNull { it.toIntOrNull() },
        )
    }

    /** Darkened palette colours for the card: keep the hue and some of the colour, drop the lightness so white text reads. */
    fun deep(c: Lab, l: Float): Int = Lab.lch(l, min(c.chroma, 0.10f), c.hue).intoGamut().toColor().toArgb()

    fun update(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val jobs = PROVIDERS.mapNotNull { (cls, layout) ->
            manager.getAppWidgetIds(ComponentName(context, cls)).takeIf { it.isNotEmpty() }?.let { it to layout }
        }
        if (jobs.isEmpty()) return
        val state = load(context)
        // A "playing" left behind by a killed process would make the clock run forever.
        val s = state?.copy(playing = state.playing && PlaybackService.running)
        val cover = s?.let { coverFile(context).takeIf(File::exists)?.let { f -> BitmapFactory.decodeFile(f.path) } }
        for ((ids, layout) in jobs) manager.updateAppWidget(ids, build(context, layout, s, cover))
    }

    private fun build(context: Context, @LayoutRes layout: Int, s: NowPlaying?, cover: Bitmap?): RemoteViews {
        val v = RemoteViews(context.packageName, layout)
        val res = context.resources
        val colors = s?.colors.orEmpty()
        val start = colors.getOrNull(0) ?: RED_A
        val end = colors.getOrNull(1) ?: RED_B
        val accent = colors.getOrNull(2) ?: ON_RED

        v.setInt(R.id.bg_base, "setColorFilter", start)
        v.setInt(R.id.bg_fade, "setColorFilter", end)
        v.setInt(R.id.play_circle, "setColorFilter", accent)
        v.setInt(R.id.play, "setColorFilter", INK)

        v.setTextViewText(R.id.title, s?.title ?: context.getString(R.string.app_name))
        v.setTextViewText(
            R.id.artist,
            when {
                s == null -> context.getString(R.string.widget_tap_to_pick)
                layout == R.layout.widget_air -> listOf(s.artist, s.album).filter { it.isNotBlank() }.joinToString(" · ")
                else -> s.artist
            },
        )

        // Cover: pre-rounded for the inset ones; before Android 12 the full-bleed ones can't be clipped by the card either.
        val radius = when (layout) {
            R.layout.widget_cover -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0f else res.getDimension(R.dimen.widget_radius)
            else -> res.getDimension(R.dimen.widget_inner_radius)
        }
        if (cover != null) {
            // bitmap side, and roughly how big the view is on screen, to scale the corner radius into the bitmap
            val (px, viewDp) = when (layout) {
                R.layout.widget_bar -> 192 to 48f
                R.layout.widget_air -> 384 to 116f
                else -> 480 to 170f
            }
            v.setImageViewBitmap(R.id.cover, rounded(cover, px, radius * px / (viewDp * res.displayMetrics.density)))
            v.setViewVisibility(R.id.cover_empty, View.GONE)
            v.setViewVisibility(R.id.cover, View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.cover, View.GONE)
            v.setViewVisibility(R.id.cover_empty, View.VISIBLE)
        }

        v.setImageViewResource(R.id.play, if (s?.playing == true) R.drawable.widget_pause else R.drawable.widget_play)
        v.setContentDescription(R.id.play_button, context.getString(if (s?.playing == true) R.string.pause else R.string.play))

        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.root, open)
        // Nothing to resume yet: play opens the app, where the music is picked.
        val canResume = s != null && LastSession.exists(context)
        v.setOnClickPendingIntent(
            R.id.play_button,
            if (!canResume) open
            else PlaybackPendingIntentBuilder(context, Player.COMMAND_PLAY_PAUSE, PlaybackService::class.java)
                // Starting playback needs the service in the foreground; pausing must not ask for it.
                .setStartAsForegroundService(s.playing.not())
                .build(),
        )
        if (layout != R.layout.widget_cover) {
            val skip = { cmd: Int -> PlaybackPendingIntentBuilder(context, cmd, PlaybackService::class.java).build() }
            v.setOnClickPendingIntent(R.id.next, if (canResume) skip(Player.COMMAND_SEEK_TO_NEXT) else open)
            v.setOnClickPendingIntent(R.id.prev, if (canResume) skip(Player.COMMAND_SEEK_TO_PREVIOUS) else open)
        }

        if (layout == R.layout.widget_air) {
            val strip = intArrayOf(R.id.pal0, R.id.pal1, R.id.pal2, R.id.pal3, R.id.pal4)
            val stops = colors.drop(3).ifEmpty { listOf(0xFFFF2A6D.toInt(), 0xFFB967FF.toInt(), 0xFF02D7F2.toInt()) }
            strip.forEachIndexed { i, id ->
                if (i < stops.size) {
                    v.setViewVisibility(id, View.VISIBLE)
                    v.setInt(id, "setColorFilter", stops[i])
                } else v.setViewVisibility(id, View.GONE)
            }
            if (s != null) {
                // Chronometer counts on its own from a base in elapsedRealtime: no updates every second.
                val pos = if (s.playing) s.positionMs + (SystemClock.elapsedRealtime() - s.at) else s.positionMs
                v.setChronometer(R.id.elapsed, SystemClock.elapsedRealtime() - pos, null, s.playing)
                v.setTextViewText(R.id.total, if (s.durationMs > 0) " / " + time(s.durationMs) else "")
                v.setViewVisibility(R.id.time_row, View.VISIBLE)
            } else v.setViewVisibility(R.id.time_row, View.GONE)
            v.setTextViewText(R.id.label, if (s?.playing == true) context.getString(R.string.widget_label_playing) else "STRAWBERRY")
        }
        return v
    }

    private fun time(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** Square centre crop of [px], with corners of [r] bitmap pixels drawn in, since widget views can't clip before Android 12. */
    private fun rounded(src: Bitmap, px: Int, r: Float): Bitmap {
        val side = min(src.width, src.height)
        val scale = px.toFloat() / side
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(
                Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(-(src.width - side) / 2f * scale, -(src.height - side) / 2f * scale)
                },
            )
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        Canvas(out).drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), r, r, paint)
        return out
    }
}
