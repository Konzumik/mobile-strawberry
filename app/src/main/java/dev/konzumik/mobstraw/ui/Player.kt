package dev.konzumik.mobstraw.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import dev.konzumik.mobstraw.MainViewModel
import dev.konzumik.mobstraw.R
import dev.konzumik.mobstraw.Tab
import dev.konzumik.mobstraw.coda.Palette
import dev.konzumik.mobstraw.coda.Spectrum

/** The bottom player: now playing, Strawberry's four buttons with the analyzer, and the seek bar. */
@Composable
fun MiniPlayer(vm: MainViewModel, land: Boolean, modifier: Modifier = Modifier) {
    val base = Modifier.fillMaxWidth().background(Pal.Panel).topLine().then(modifier)
    if (land) {
        Row(
            base.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            NowInfo(vm, Modifier.weight(1f), 36.dp)
            Controls(vm, Modifier, analyzerWidth = 96.dp)
            SeekRow(vm, Modifier.weight(1.2f))
        }
    } else {
        Column(base.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NowInfo(vm, Modifier.fillMaxWidth(), 42.dp)
            Controls(vm, Modifier.fillMaxWidth(), analyzerWidth = null)
            SeekRow(vm, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun NowInfo(vm: MainViewModel, modifier: Modifier, coverSize: Dp) {
    val t = vm.currentTrack
    Row(
        modifier.clip(RoundedCornerShape(4.dp)).clickable { vm.tab = Tab.Context },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(t, Modifier.size(coverSize))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            T(t?.title ?: stringResource(R.string.nothing_playing), 13.5.sp, weight = FontWeight.SemiBold)
            T(
                t?.let { listOf(it.artist, it.album).filter(String::isNotBlank).joinToString(" · ") } ?: stringResource(R.string.tap_a_track),
                12.sp,
                Pal.Muted,
            )
        }
    }
}

@Composable
private fun Controls(vm: MainViewModel, modifier: Modifier, analyzerWidth: Dp?) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        CtlButton(R.drawable.media_skip_backward, stringResource(R.string.previous), vm::previous)
        CtlButton(
            if (vm.isPlaying) R.drawable.media_playback_pause else R.drawable.media_playback_start,
            stringResource(if (vm.isPlaying) R.string.pause else R.string.play),
            vm::togglePlay,
        )
        CtlButton(R.drawable.media_playback_stop, stringResource(R.string.stop), vm::stop)
        CtlButton(R.drawable.media_skip_forward, stringResource(R.string.next), vm::next)
        Analyzer(
            vm,
            if (analyzerWidth != null) Modifier.width(analyzerWidth).height(34.dp) else Modifier.weight(1f).height(34.dp),
        )
        Toggle(
            R.drawable.media_playlist_repeat, stringResource(R.string.repeat), vm.repeatMode != Player.REPEAT_MODE_OFF,
            badge = if (vm.repeatMode == Player.REPEAT_MODE_ONE) "1" else null,
            onClick = vm::cycleRepeat,
        )
        Toggle(R.drawable.media_playlist_shuffle, stringResource(R.string.shuffle), vm.shuffle, onClick = vm::toggleShuffle)
    }
}

@Composable
private fun CtlButton(icon: Int, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(icon), null, Modifier.size(34.dp))
    }
}

@Composable
private fun Toggle(icon: Int, label: String, on: Boolean, badge: String? = null, onClick: () -> Unit) {
    Box(
        Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (on) Pal.Raise else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label }
            .alpha(if (on) 1f else 0.45f),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(icon), null, Modifier.size(22.dp))
        if (badge != null) T(badge, 9.sp, Pal.Fg, Modifier.align(Alignment.BottomEnd).padding(end = 2.dp), weight = FontWeight.Bold)
    }
}

@Composable
private fun SeekRow(vm: MainViewModel, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        T(fmt(vm.positionMs), 11.5.sp, Pal.Muted, mono = true)
        SeekBar(vm.positionMs, vm.durationMs, vm::seek, Modifier.weight(1f))
        T(fmt(vm.durationMs), 11.5.sp, Pal.Muted, mono = true)
    }
}

@Composable
private fun SeekBar(position: Long, duration: Long, onSeek: (Long) -> Unit, modifier: Modifier) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val dur by rememberUpdatedState(duration)
    val seek by rememberUpdatedState(onSeek)
    val frac = drag ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Canvas(
        modifier
            .height(24.dp)
            .pointerInput(Unit) { detectTapGestures { seek((it.x / size.width * dur).toLong()) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
                    onDragEnd = {
                        drag?.let { f -> seek((f * dur).toLong()) }
                        drag = null
                    },
                    onDragCancel = { drag = null },
                ) { change, _ -> drag = (change.position.x / size.width).coerceIn(0f, 1f) }
            },
    ) {
        val y = size.height / 2
        val r = 6.5.dp.toPx()
        val x = r + (size.width - 2 * r) * frac
        drawLine(Pal.Track, Offset(r, y), Offset(size.width - r, y), 3.dp.toPx(), StrokeCap.Round)
        drawLine(Pal.Accent, Offset(r, y), Offset(x, y), 3.dp.toPx(), StrokeCap.Round)
        drawCircle(Pal.ThumbRim, r, Offset(x, y))
        drawCircle(Pal.Thumb, r - 2.dp.toPx(), Offset(x, y))
    }
}

/**
 * The little analyzer: Strawberry's red blocks or one of coda's modes in the cover's colours,
 * on the real spectrum either way. A tap switches to the next look.
 */
@Composable
private fun Analyzer(vm: MainViewModel, modifier: Modifier) {
    val spectrum = remember { Spectrum(48) }
    val blend = remember { Palette.Blend(vm.palette) }
    val fx = remember { Fx() }
    LaunchedEffect(vm.palette) { blend.setTarget(vm.palette) }
    val frame by rememberSpectrumFrame(spectrum, playing = { vm.isPlaying }, busy = { blend.animating }) { dt -> blend.update(dt) }
    val mode = vm.miniViz.mode
    Canvas(
        modifier
            .clip(RoundedCornerShape(3.dp))
            .clickable(onClickLabel = stringResource(R.string.change_visualizer), onClick = vm::cycleMiniViz),
    ) {
        frame // redraw on every analyzer frame
        val a = spectrum.analyzer
        if (mode != null) {
            drawCoda(mode, a, blend.gradient(), fx, null, barWidth = 3.dp, barGap = 1.dp)
            return@Canvas
        }
        val step = 4.dp.toPx()
        val w = 3.dp.toPx()
        val n = (size.width / step).toInt().coerceIn(1, 160)
        if (a.bands != n) a.setBands(n)
        val brush = Brush.verticalGradient(
            0f to Pal.VizTop, 0.4f to Pal.VizMid, 1f to Pal.VizLow,
            startY = 0f, endY = size.height,
        )
        for (i in 0 until n) {
            val x = i * step
            val h = a.levels[i] * size.height
            if (h > 0.5f) drawRect(brush, Offset(x, size.height - h), Size(w, h))
            val p = a.peaks[i]
            if (p > 0.01f) drawRect(Pal.VizPeak, Offset(x, size.height - p * size.height - 2.dp.toPx()), Size(w, 1.5.dp.toPx()))
        }
    }
}
