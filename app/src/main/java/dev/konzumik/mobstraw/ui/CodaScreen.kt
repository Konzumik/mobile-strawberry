package dev.konzumik.mobstraw.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.konzumik.mobstraw.MainViewModel
import dev.konzumik.mobstraw.R
import dev.konzumik.mobstraw.Tab
import dev.konzumik.mobstraw.coda.Analyzer
import dev.konzumik.mobstraw.coda.CodaMode
import dev.konzumik.mobstraw.coda.Gradient
import dev.konzumik.mobstraw.coda.Lab
import dev.konzumik.mobstraw.coda.Palette
import dev.konzumik.mobstraw.coda.Spectrum
import dev.konzumik.mobstraw.coda.sample
import dev.konzumik.mobstraw.coda.textColor
import dev.konzumik.mobstraw.lyrics.Lyrics
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Runs [spectrum] every frame while music plays, until the bars settle after it stops, and while [busy] says
 * an animation is still going. Sleeps otherwise, until playback starts or [wake] changes.
 */
@Composable
fun rememberSpectrumFrame(
    spectrum: Spectrum,
    playing: () -> Boolean,
    wake: () -> Int = { 0 },
    busy: () -> Boolean = { false },
    onFrame: (Float) -> Unit = {},
): State<Long> {
    val frame = remember { mutableLongStateOf(0L) }
    val tick by rememberUpdatedState(onFrame)
    LaunchedEffect(spectrum) {
        var last = 0L
        while (isActive) {
            if (!playing() && spectrum.analyzer.idle && !busy()) {
                val woke = wake()
                snapshotFlow { playing() || wake() != woke }.first { it }
                last = 0L
            }
            withFrameNanos { now ->
                val dt = if (last == 0L) 1f / 60 else ((now - last) / 1e9f).coerceIn(1e-4f, 0.1f)
                last = now
                spectrum.step(dt)
                tick(dt)
                frame.longValue = now
            }
        }
    }
    return frame
}

private val CodaBg = Color(0xFF0B0809)
private val Dim = Color(0xFF6B6B85)
private const val MAX_BARS = 110
private const val SWITCH_S = 0.15f
private const val TOAST_S = 1.4f
private const val SPIN = 0.06f // rad/s
private const val TAU = (2 * PI).toFloat()
private const val LYRIC_SWAP_S = 0.3f

/** Animation state that changes every frame and shouldn't recompose anything. */
internal class Fx {
    var switchTo: CodaMode? = null
    var switchT = 0f
    var bright = 1f
    var toast = 0f
    var rot = 0f
    var statusIn = 0f
    // lyrics: the line being sung, the one leaving, and how far the swap has gone (0…1)
    var posMs = 0L
    var lyricIdx = -1
    var lyricFrom = -1
    var lyricT = 1f
    val busy: Boolean get() = switchTo != null || toast > 0f || lyricT < 1f
}

/** coda (github.com/Konzumik/coda) inside the app: the spectrum of what's playing, painted in the colours of its cover. */
@Composable
fun CodaScreen(vm: MainViewModel, fullscreen: Boolean) {
    val t = vm.currentTrack
    val spectrum = remember { Spectrum(64) }
    val blend = remember { Palette.Blend(vm.palette) }
    val fx = remember { Fx() }
    val wake = remember { mutableIntStateOf(0) }
    val measurer = rememberTextMeasurer()
    val cover = vm.cover
    var titleColor by remember { mutableStateOf(Color.White) }
    var artistColor by remember { mutableStateOf(Color.White) }
    var status by remember { mutableStateOf("") }
    val statusLive = stringResource(R.string.coda_status_live)
    val statusSilent = stringResource(R.string.coda_status_silent)
    val modeTitles = CodaMode.entries.map { stringResource(it.title).uppercase() }

    fun refreshText() {
        val stops = blend.current()
        titleColor = textColor(stops[Palette.STOPS - 1], 0.8f)
        artistColor = textColor(stops[Palette.STOPS / 2], 0.68f)
    }

    LaunchedEffect(vm.palette) {
        blend.setTarget(vm.palette)
        refreshText()
        wake.intValue++
    }

    fun select(k: CodaMode) {
        if (k != (fx.switchTo ?: vm.codaMode)) {
            fx.switchTo = k
            fx.switchT = 0f
        }
        fx.toast = TOAST_S
        wake.intValue++
    }

    val frame by rememberSpectrumFrame(
        spectrum,
        playing = { vm.isPlaying },
        wake = { wake.intValue },
        busy = { blend.animating || fx.busy },
    ) { dt ->
        blend.update(dt)
        if (blend.animating) refreshText()
        fx.rot = (fx.rot + dt * SPIN) % TAU
        fx.switchTo?.let { to ->
            fx.switchT += dt / SWITCH_S
            if (fx.switchT >= 0.5f) vm.codaMode = to
            if (fx.switchT >= 1f) {
                fx.switchTo = null
                fx.bright = 1f
            } else {
                fx.bright = abs(2f * fx.switchT - 1f)
            }
        }
        if (fx.toast > 0f) fx.toast -= dt
        vm.lyrics?.takeIf { it.synced && vm.codaLyrics }?.let { l ->
            fx.posMs = vm.livePositionMs()
            val idx = l.indexAt(fx.posMs + LYRICS_LEAD_MS)
            if (idx != fx.lyricIdx) {
                fx.lyricFrom = fx.lyricIdx
                fx.lyricIdx = idx
                fx.lyricT = 0f
            }
        }
        fx.lyricT = min(fx.lyricT + dt / LYRIC_SWAP_S, 1f)
        fx.statusIn -= dt
        if (fx.statusIn <= 0f) {
            fx.statusIn = 0.25f
            val a = spectrum.analyzer
            status = if (spectrum.live) String.format(Locale.ROOT, statusLive, a.ceilingDb, a.bands) else statusSilent
        }
    }

    if (fullscreen) {
        val activity = LocalActivity.current
        val view = LocalView.current
        DisposableEffect(activity) {
            val window = activity?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
        }
        BackHandler { vm.tab = Tab.Context }
    }
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(CodaBg)
            .then(if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier),
    ) {
        // the header: cover and the track in the palette's colours (in Ring the cover moves to the center)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (fullscreen) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val c = cover
            if (c != null && vm.codaMode != CodaMode.Ring) {
                Image(c, null, Modifier.size(if (fullscreen) 52.dp else 68.dp).clip(RoundedCornerShape(2.dp)), contentScale = ContentScale.Crop)
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                if (t == null) {
                    T(stringResource(R.string.coda_waiting), 14.sp, Dim, mono = true)
                } else {
                    T(t.title.uppercase(), 16.sp, titleColor, weight = FontWeight.Bold)
                    if (t.artist.isNotBlank()) T(t.artist, 13.sp, artistColor)
                    if (t.album.isNotBlank()) T(t.album, 12.sp, Dim)
                }
            }
        }
        Canvas(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = {
                            if (abs(total) > 48.dp.toPx()) {
                                val all = CodaMode.entries
                                val from = fx.switchTo ?: vm.codaMode
                                select(all[(from.ordinal + if (total < 0) 1 else all.size - 1) % all.size])
                            }
                        },
                    ) { _, d -> total += d }
                }
                .pointerInput(Unit) { detectTapGestures { select(fx.switchTo ?: vm.codaMode) } },
        ) {
            frame // redraw on every analyzer frame
            val grad = blend.gradient()
            val lyrics = vm.lyrics?.takeIf { it.synced && vm.codaLyrics }
            // with synced lyrics the spectrum moves down and the line gets its own band on top
            val band = if (lyrics != null) (if (size.width > size.height) 78.dp else 96.dp).toPx() else 0f
            inset(0f, band, 0f, 0f) { drawCoda(vm.codaMode, spectrum.analyzer, grad, fx, cover) }
            if (lyrics != null) drawLyrics(lyrics, fx, measurer, band, grad, titleColor, artistColor)
            drawToast(vm.codaMode, modeTitles, grad, fx, measurer, band)
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            T(status, 11.sp, Dim, Modifier.weight(1f), mono = true)
            T(stringResource(if (fullscreen) R.string.coda_hint_fullscreen else R.string.coda_hint), 11.sp, Dim, mono = true)
        }
    }
}

internal fun DrawScope.drawCoda(
    kind: CodaMode,
    a: Analyzer,
    grad: Gradient,
    fx: Fx,
    cover: ImageBitmap?,
    barWidth: Dp = 5.dp,
    barGap: Dp = 2.dp,
) {
    // bar layout like coda's Layout: as many as fit, at most MAX_BARS, centered
    val gap = barGap.toPx()
    var barW = barWidth.toPx()
    var n = ((size.width + gap) / (barW + gap)).toInt()
    if (n > MAX_BARS) {
        n = MAX_BARS
        barW = (size.width + gap) / n - gap
    }
    n = max(n, 8)
    if (a.bands != n) a.setBands(n)
    val left = (size.width - (n * barW + (n - 1) * gap)) / 2

    val lut = Array(32) { grad.lab(it / 31f) }
    val colors = lut.map { it.toColor() }
    val peakColors = lut.map { it.mix(Lab.WHITE, 0.55f).toColor() }
    fun peakColor(v: Float) = peakColors[(v * 31).roundToInt().coerceIn(0, 31)]
    val alpha = fx.bright
    val peakH = 2.dp.toPx()

    when (kind) {
        CodaMode.Bars -> {
            val h = size.height
            val brush = Brush.verticalGradient(colors, startY = h, endY = 0f)
            for (i in 0 until n) {
                val x = left + i * (barW + gap)
                val lv = a.levels[i] * h
                if (lv > 0.5f) drawRect(brush, Offset(x, h - lv), Size(barW, lv), alpha = alpha)
                val pk = a.peaks[i]
                if (pk > a.levels[i] + 0.004f) drawRect(peakColor(pk), Offset(x, h - pk * h - peakH), Size(barW, peakH), alpha = alpha)
            }
        }

        // bars over an axis and a dim reflection under it, like neon on wet asphalt
        CodaMode.Mirror -> {
            val up = size.height * 0.62f
            val down = size.height - up
            val brush = Brush.verticalGradient(colors, startY = up, endY = 0f)
            // reflection at depth d: the colour of the same height above the axis, dimmed, fading further down
            val reflect = Brush.verticalGradient(
                List(8) { k ->
                    val f = k / 7f
                    grad.lab(min(f * down / up, 1f)).scale(0.5f * (1f - 0.6f * f)).toColor()
                },
                startY = up, endY = size.height,
            )
            val axisGap = 1.dp.toPx()
            for (i in 0 until n) {
                val x = left + i * (barW + gap)
                val lv = a.levels[i] * up
                if (lv > 0.5f) drawRect(brush, Offset(x, up - lv), Size(barW, lv), alpha = alpha)
                val pk = a.peaks[i]
                if (pk > a.levels[i] + 0.004f) drawRect(peakColor(pk), Offset(x, up - pk * up - peakH), Size(barW, peakH), alpha = alpha)
                val len = a.levels[i] * 0.9f * down
                if (len > 0.5f) drawRect(reflect, Offset(x, up + axisGap), Size(barW, len), alpha = alpha)
            }
        }

        // a solid silhouette with a lit ridge; behind it a dark far range made of the peaks, slowly settling
        CodaMode.Mountains -> {
            val h = size.height
            val step = 2.dp.toPx()
            val front = Path().apply { moveTo(0f, h) }
            val back = Path().apply { moveTo(0f, h) }
            val ridge = Path()
            var x = 0f
            while (true) {
                val u = x / size.width
                val v = sample(a.levels, u)
                val p = max(sample(a.peaks, u), v)
                front.lineTo(x, h - v * h)
                back.lineTo(x, h - p * h)
                if (x == 0f) ridge.moveTo(x, h - v * h) else ridge.lineTo(x, h - v * h)
                if (x >= size.width) break
                x = min(x + step, size.width)
            }
            front.lineTo(size.width, h)
            front.close()
            back.lineTo(size.width, h)
            back.close()
            drawPath(back, Brush.verticalGradient(lut.map { it.scale(0.36f).toColor() }, startY = h, endY = 0f), alpha = alpha)
            drawPath(front, Brush.verticalGradient(colors, startY = h, endY = 0f), alpha = alpha)
            drawPath(
                ridge,
                Brush.verticalGradient(lut.map { it.mix(Lab.WHITE, 0.3f).toColor() }, startY = h, endY = 0f),
                alpha = alpha,
                style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }

        // the cover in the center, the spectrum as rays around it: bass at the bottom, highs on top, halves mirrored
        CodaMode.Ring -> run ring@{
            val cx = size.width / 2
            val cy = size.height / 2
            val m = min(size.width, size.height)
            val side = m * 0.3f
            // a bit more than half the diagonal (0.707), so the cover's corners stay off the rays
            val r0 = side * 0.76f
            val len = m / 2 - 4.dp.toPx() - r0
            if (len < 8.dp.toPx()) return@ring
            // a round cover; without one, a record in the palette's colours that spins while music plays
            val discR = r0 - 6.dp.toPx()
            if (cover != null) roundCover(cover, Offset(cx, cy), discR, alpha) else vinyl(Offset(cx, cy), discR, grad, fx.rot * 20f, alpha)
            drawCircle(colors[0], r0 - 3.dp.toPx(), Offset(cx, cy), alpha = alpha, style = Stroke(1.2.dp.toPx()))
            val outer = r0 + len
            val rays = Brush.radialGradient(
                *Array(9) { k -> val f = k / 8f; ((r0 + f * len) / outer) to grad.lab(f).toColor() },
                center = Offset(cx, cy),
                radius = outer,
            )
            val peakC = grad.lab(1f).mix(Lab.WHITE, 0.55f).toColor()
            val count = (TAU * r0 / 3.2.dp.toPx()).toInt()
            val stroke = 2.dp.toPx()
            for (k in 0 until count) {
                val ang = TAU * k / count + fx.rot
                // angle from the bottom of the screen (y grows down, so the bottom is π/2)
                val fromBottom = ((ang - PI.toFloat() / 2) % TAU + TAU) % TAU
                val u = (if (fromBottom > PI) TAU - fromBottom else fromBottom) / PI.toFloat()
                val v = sample(a.levels, u)
                val (c, s) = cos(ang) to sin(ang)
                if (v * len > 0.5f) {
                    drawLine(rays, Offset(cx + r0 * c, cy + r0 * s), Offset(cx + (r0 + v * len) * c, cy + (r0 + v * len) * s), stroke, StrokeCap.Round, alpha = alpha)
                }
                val p = sample(a.peaks, u)
                if (p > v + 0.02f) drawCircle(peakC, 1.4.dp.toPx(), Offset(cx + (r0 + p * len) * c, cy + (r0 + p * len) * s), alpha = alpha)
            }
        }
    }
}

/** The cover cropped to a centered square and cut into a circle. */
private fun DrawScope.roundCover(cover: ImageBitmap, c: Offset, r: Float, alpha: Float) {
    val side = min(cover.width, cover.height)
    clipPath(Path().apply { addOval(Rect(c, r)) }) {
        drawImage(
            cover,
            srcOffset = IntOffset((cover.width - side) / 2, (cover.height - side) / 2),
            srcSize = IntSize(side, side),
            dstOffset = IntOffset((c.x - r).roundToInt(), (c.y - r).roundToInt()),
            dstSize = IntSize((2 * r).roundToInt(), (2 * r).roundToInt()),
            alpha = alpha,
        )
    }
}

/** A vinyl record for tracks without a cover: grooves, a label in the palette's colours, a turning glint. */
private fun DrawScope.vinyl(c: Offset, r: Float, grad: Gradient, angle: Float, alpha: Float) {
    drawCircle(Color(0xFF121014), r, c, alpha = alpha)
    val groove = grad.lab(0.5f).scale(0.7f).toColor()
    val step = 2.4.dp.toPx()
    var rr = r * 0.94f
    while (rr > r * 0.42f) {
        drawCircle(groove, rr, c, alpha = alpha * 0.16f, style = Stroke(0.7.dp.toPx()))
        rr -= step
    }
    rotate(Math.toDegrees(angle.toDouble()).toFloat(), c) {
        // two opposite glints, like light on a spinning record
        val glint = Color.White.copy(alpha = 0.07f * alpha)
        drawArc(glint, -20f, 40f, true, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r))
        drawArc(glint, 160f, 40f, true, Offset(c.x - r, c.y - r), Size(2 * r, 2 * r))
        val label = r * 0.38f
        drawCircle(Brush.sweepGradient(List(7) { grad.lab(if (it <= 3) it / 3f else (6 - it) / 3f).toColor() }, c), label, c, alpha = alpha)
        drawCircle(Color.Black.copy(alpha = 0.25f), label * 0.55f, c, alpha = alpha, style = Stroke(0.8.dp.toPx()))
    }
    drawCircle(CodaBg, r * 0.05f, c, alpha = alpha)
}

/** " 01 ━━ BARS " in the corner after a switch, under the lyrics band if there is one; [titles] by mode ordinal. */
private fun DrawScope.drawToast(kind: CodaMode, titles: List<String>, grad: Gradient, fx: Fx, measurer: TextMeasurer, top: Float) {
    if (fx.toast <= 0f) return
    val target = fx.switchTo ?: kind
    val text = String.format(Locale.ROOT, " %02d ━━ %s ", target.ordinal + 1, titles[target.ordinal])
    val layout = measurer.measure(text, TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp))
    drawText(
        layout,
        color = grad.lab(1f).mix(Lab.WHITE, 0.2f).toColor(),
        topLeft = Offset(size.width - layout.size.width - 8.dp.toPx(), top + 4.dp.toPx()),
        alpha = (fx.toast / 0.4f).coerceIn(0f, 1f),
    )
}

/**
 * The sung line in the band above the spectrum: neon in the cover's colours, filled left to right like karaoke,
 * the next line dim under it. On a line change the old one floats up and fades while the new one rises in.
 */
private fun DrawScope.drawLyrics(l: Lyrics, fx: Fx, measurer: TextMeasurer, band: Float, grad: Gradient, bright: Color, dim: Color) {
    val land = size.width > size.height
    val width = (size.width - 40.dp.toPx()).toInt().coerceAtLeast(1)
    val left = (size.width - width) / 2
    val big = TextStyle(
        fontSize = if (land) 22.sp else 20.sp,
        lineHeight = if (land) 26.sp else 24.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
    val small = TextStyle(fontSize = 13.sp, textAlign = TextAlign.Center)
    val glow = Shadow(grad.lab(0.5f).toColor().copy(alpha = 0.9f), Offset.Zero, 22f)
    val ease = 1f - (1f - fx.lyricT) * (1f - fx.lyricT)
    val slide = 12.dp.toPx()
    val centerY = band * 0.42f

    fun text(i: Int) = l.lines.getOrNull(i)?.text?.ifBlank { "♪" }
    fun measure(t: String, style: TextStyle, lines: Int) =
        measurer.measure(t, style, overflow = TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints.fixedWidth(width))

    /** How much of line i is sung: its time up to the next line, capped by a rough singing speed. */
    fun progress(i: Int): Float {
        val line = l.lines[i]
        val next = l.lines.getOrNull(i + 1)?.timeMs ?: (line.timeMs + 5000)
        val sung = min(next - line.timeMs, max(1500L, line.text.length * 90L)).toFloat()
        return ((fx.posMs + LYRICS_LEAD_MS - line.timeMs) / sung).coerceIn(0f, 1f)
    }

    fun sung(layout: TextLayoutResult, top: Float, alpha: Float, p: Float) {
        val tl = Offset(left, top)
        drawText(layout, color = bright, topLeft = tl, alpha = alpha * 0.32f)
        val pad = 6.dp.toPx()
        var rest = p * (0 until layout.lineCount).sumOf { (layout.getLineRight(it) - layout.getLineLeft(it)).toDouble() }.toFloat()
        for (li in 0 until layout.lineCount) {
            val l0 = layout.getLineLeft(li)
            val w = layout.getLineRight(li) - l0
            val fill = rest.coerceIn(0f, w)
            rest -= w
            if (fill <= 0f) break
            clipRect(tl.x + l0 - pad, tl.y + layout.getLineTop(li) - pad, tl.x + l0 + fill, tl.y + layout.getLineBottom(li) + pad) {
                drawText(layout, color = bright, topLeft = tl, alpha = alpha, shadow = glow)
            }
        }
    }

    if (fx.lyricT < 1f) text(fx.lyricFrom)?.let {
        val layout = measure(it, big, 2)
        sung(layout, centerY - layout.size.height / 2f - slide * ease, 1f - ease, 1f)
    }
    val current = text(fx.lyricIdx)
    var nextTop = centerY
    if (current != null) {
        val layout = measure(current, big, 2)
        val top = centerY - layout.size.height / 2f + slide * (1f - ease)
        sung(layout, top, ease, progress(fx.lyricIdx))
        nextTop = top + layout.size.height + 3.dp.toPx()
    }
    text(fx.lyricIdx + 1)?.let {
        drawText(measure(it, small, 1), color = dim, topLeft = Offset(left, nextTop), alpha = 0.55f * ease)
    }
}
