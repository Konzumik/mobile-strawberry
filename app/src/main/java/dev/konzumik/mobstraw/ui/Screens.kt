package dev.konzumik.mobstraw.ui

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.konzumik.mobstraw.MainViewModel
import dev.konzumik.mobstraw.R
import dev.konzumik.mobstraw.Tab
import dev.konzumik.mobstraw.data.Artist
import dev.konzumik.mobstraw.data.Extra
import dev.konzumik.mobstraw.data.Track
import dev.konzumik.mobstraw.lyrics.LRC_FILE
import dev.konzumik.mobstraw.lyrics.Lyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

/* ---------- Context ---------- */

@Composable
fun NowPlayingScreen(vm: MainViewModel, land: Boolean) {
    val t = vm.currentTrack
    if (t == null) {
        Empty(R.drawable.strawberry, stringResource(R.string.context_empty))
        return
    }
    val x = vm.extras[t.id]
    val context = LocalContext.current
    val sampleRate by produceState(x?.sampleRate ?: 0, t.id) { if (value <= 0) value = probeSampleRate(context, t.uri) }
    val scroll = rememberScrollState()
    if (land) {
        Row(Modifier.fillMaxSize().verticalScroll(scroll).padding(18.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Cover(t, Modifier.size(220.dp), px = 640, corner = 2.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Heading(t)
                Facts(t, x, sampleRate)
                LyricsBlock(vm)
            }
        }
    } else {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Heading(t)
            Cover(t, Modifier.fillMaxWidth().aspectRatio(1f), px = 1024, corner = 2.dp)
            Facts(t, x, sampleRate)
            LyricsBlock(vm)
        }
    }
}

@Composable
private fun Heading(t: Track) {
    Column {
        T(if (t.artist.isBlank()) t.title else "${t.title} - ${t.artist}", 18.sp, weight = FontWeight.Bold, maxLines = 3)
        T(listOfNotNull(t.album.ifBlank { stringResource(R.string.unknown_album) }, t.year.takeIf { it > 0 }?.toString()).joinToString(" · "), 14.sp, Pal.Muted)
    }
}

@Composable
private fun Facts(t: Track, x: Extra?, sampleRate: Int) {
    val khz = sampleRate / 1000.0
    val facts = listOf(
        stringResource(R.string.fact_type) to t.format,
        stringResource(R.string.fact_bitrate) to (t.bitrateKbps.takeIf { it > 0 }?.let { stringResource(R.string.unit_kbps, it) } ?: "—"),
        stringResource(R.string.fact_rate) to when {
            sampleRate <= 0 -> "—"
            khz % 1.0 == 0.0 -> stringResource(R.string.unit_khz, khz.toInt().toString())
            else -> stringResource(R.string.unit_khz, String.format(LocalLocale.current.platformLocale, "%.1f", khz))
        },
        stringResource(R.string.fact_plays) to (x?.plays?.toString() ?: "—"),
    )
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).border(1.dp, Pal.Line, RoundedCornerShape(6.dp))) {
        facts.forEachIndexed { i, (k, v) ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Pal.Line))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp)) {
                T(k.uppercase(), 10.5.sp, Pal.Dim, letterSpacing = 0.07.em)
                T(v, 13.sp, mono = true, weight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun LyricsBlock(vm: MainViewModel) {
    val l = vm.lyrics
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.view_media_lyrics), null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            T(stringResource(R.string.lyrics).uppercase(), 12.sp, Pal.Dim, Modifier.weight(1f), letterSpacing = 0.08.em)
            if (l != null) {
                val source = if (l.source == LRC_FILE) stringResource(R.string.lyrics_source_lrc) else l.source
                T(if (l.synced) stringResource(R.string.lyrics_synced, source) else source, 11.sp, Pal.Dim)
            }
        }
        Spacer(Modifier.height(8.dp))
        val body = Pal.Lyrics
        when {
            l == null && vm.lyricsLoading -> Text(stringResource(R.string.lyrics_searching), color = Pal.Muted, fontSize = 14.sp)
            l == null -> Text(stringResource(R.string.lyrics_not_found), color = body, fontSize = 14.sp)
            l.instrumental -> Text(stringResource(R.string.lyrics_instrumental), color = body, fontSize = 14.sp)
            l.synced -> SyncedLyrics(vm, l)
            else -> Text(l.plain.orEmpty(), color = body, fontSize = 14.sp, lineHeight = 22.sp)
        }
    }
}

/** Lines show up a touch early, the way a singer's breath comes before the word. */
const val LYRICS_LEAD_MS = 150L

/** A window over the lyrics: the sung line in the middle, the edges fade out, a tap on a line jumps there. */
@Composable
private fun SyncedLyrics(vm: MainViewModel, l: Lyrics) {
    val position by produceState(vm.livePositionMs(), l) {
        while (true) {
            value = vm.livePositionMs()
            delay(80)
        }
    }
    val current = l.indexAt(position + LYRICS_LEAD_MS)
    val state = rememberLazyListState()
    LaunchedEffect(current) { state.animateScrollToItem(current.coerceAtLeast(0)) }
    val window = 240.dp
    LazyColumn(
        Modifier
            .fillMaxWidth()
            .height(window)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(0f to Color.Transparent, 0.22f to Color.Black, 0.78f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn,
                )
            },
        state = state,
        contentPadding = PaddingValues(vertical = window / 2 - 18.dp),
    ) {
        itemsIndexed(l.lines) { i, line ->
            val active = i == current
            val color by animateColorAsState(
                when {
                    active -> Pal.Fg
                    i < current -> Pal.Dim
                    else -> Pal.Muted
                },
                label = "lyric",
            )
            Text(
                line.text.ifBlank { "♪" },
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { vm.seek(line.timeMs) }
                    .padding(horizontal = 4.dp, vertical = 5.dp),
                color = color,
                fontSize = if (active) 18.sp else 15.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                lineHeight = 23.sp,
            )
        }
    }
}

private suspend fun probeSampleRate(context: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
    val ex = MediaExtractor()
    try {
        ex.setDataSource(context, uri, null)
        (0 until ex.trackCount).map { ex.getTrackFormat(it) }
            .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            ?.getInteger(MediaFormat.KEY_SAMPLE_RATE) ?: 0
    } catch (e: Exception) {
        0
    } finally {
        ex.release()
    }
}

/* ---------- Collection ---------- */

@Composable
fun LibraryScreen(vm: MainViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(vm.searchFocus) {
        if (vm.searchFocus == Tab.Library) {
            focus.requestFocus()
            vm.searchFocused()
        }
    }
    val q = query.trim().lowercase()
    val artists = remember(vm.library, q) { filter(vm.library.artists, q) }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().background(Pal.Bg).bottomLine().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SearchField(query, { query = it }, stringResource(R.string.search_collection), focus, Modifier.fillMaxWidth())
            T(stringResource(R.string.grouping), 11.5.sp, Pal.Dim)
        }
        if (artists.isEmpty()) {
            Empty(R.drawable.library_music, if (q.isEmpty()) stringResource(R.string.collection_empty) else stringResource(R.string.nothing_found, query))
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp)) {
            for (a in artists) {
                val ak = "a:" + a.name
                val aOpen = q.isNotEmpty() || open[ak] == true
                item(key = ak) {
                    NodeRow(0, aOpen, { Image(painterResource(R.drawable.albums), null, Modifier.size(28.dp)) }, a.name, a.count) { open[ak] = !aOpen }
                }
                if (!aOpen) continue
                for (al in a.albums) {
                    val bk = ak + "/" + al.title
                    val bOpen = q.isNotEmpty() || open[bk] == true
                    item(key = bk) {
                        val name = al.title.ifBlank { stringResource(R.string.unknown_album) } + (al.year.takeIf { it > 0 }?.let { " ($it)" } ?: "")
                        NodeRow(1, bOpen, { Cover(al.tracks.first(), Modifier.size(38.dp), px = 120, corner = 2.dp) }, name, al.tracks.size) { open[bk] = !bOpen }
                    }
                    if (!bOpen) continue
                    val ids = al.tracks.map { it.id }
                    itemsIndexed(al.tracks, key = { _, t -> "t:${t.id}" }) { i, t ->
                        TrackRow(
                            t, t.id == vm.currentId, vm.isPlaying,
                            onClick = { vm.playList(ids, i, -1) },
                            onLongClick = { vm.enqueue(t.id) },
                            startPadding = 52.dp,
                        )
                    }
                }
            }
        }
    }
}

private fun filter(artists: List<Artist>, q: String): List<Artist> = if (q.isEmpty()) artists else artists.mapNotNull { a ->
    val artistHit = a.name.lowercase().contains(q)
    val albums = a.albums.mapNotNull { al ->
        if (artistHit || al.title.lowercase().contains(q)) al
        else al.tracks.filter { it.title.lowercase().contains(q) }.takeIf { it.isNotEmpty() }?.let { al.copy(tracks = it) }
    }
    if (albums.isEmpty()) null else a.copy(albums = albums)
}

@Composable
private fun NodeRow(level: Int, expanded: Boolean?, icon: @Composable () -> Unit, name: String, count: Int, onClick: () -> Unit) {
    val angle by animateFloatAsState(if (expanded == true) 90f else 0f, label = "arrow")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(onClick = onClick)
            .padding(start = 14.dp + 24.dp * level, end = 14.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (expanded != null) Text("▶", Modifier.width(10.dp).rotate(angle), color = Pal.Muted, fontSize = 10.sp)
        icon()
        T(name, 14.sp, modifier = Modifier.weight(1f))
        T("$count", 12.sp, Pal.Dim)
    }
}

/* ---------- Queue ---------- */

@Composable
fun QueueScreen(vm: MainViewModel) {
    if (vm.queue.isEmpty()) {
        Empty(R.drawable.footsteps, stringResource(R.string.queue_empty))
        return
    }
    val ids = vm.queue.toList()
    val total = ids.sumOf { vm.library.byId[it]?.durationMs ?: 0 }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().bottomLine().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            T("${tracksLabel(ids.size)} - [ ${fmt(total)} ]", 13.sp, Pal.Muted, Modifier.weight(1f))
            Box(Modifier.clip(RoundedCornerShape(5.dp)).background(Pal.Raise).clickable(onClick = vm::clearQueue).padding(horizontal = 10.dp, vertical = 6.dp)) {
                T(stringResource(R.string.clear), 13.sp)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp)) {
            itemsIndexed(ids) { i, id ->
                val t = vm.library.byId[id] ?: return@itemsIndexed
                TrackRow(t, current = false, playing = false, onClick = { vm.playQueued(i) }, onLongClick = {}, number = i + 1)
            }
        }
    }
}

/* ---------- Files ---------- */

@Composable
fun FilesScreen(vm: MainViewModel) {
    val root = vm.library.root
    val found = root.at(vm.filesPath)
    LaunchedEffect(found == null) { if (found == null) vm.filesPath = emptyList() }
    val folder = found ?: root
    BackHandler(vm.filesPath.isNotEmpty()) { vm.filesPath = vm.filesPath.dropLast(1) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(Pal.Panel).bottomLine().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val canGoUp = vm.filesPath.isNotEmpty()
            Box(
                Modifier
                    .size(32.dp)
                    .alpha(if (canGoUp) 1f else 0.35f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Pal.Raise)
                    .clickable(enabled = canGoUp, onClickLabel = stringResource(R.string.folder_up)) { vm.filesPath = vm.filesPath.dropLast(1) },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(16.dp)) {
                    val s = 1.8.dp.toPx()
                    drawLine(Pal.Fg, Offset(size.width / 2, size.height), Offset(size.width / 2, 0f), s, StrokeCap.Round)
                    drawLine(Pal.Fg, Offset(size.width / 2, 0f), Offset(size.width * 0.15f, size.height * 0.4f), s, StrokeCap.Round)
                    drawLine(Pal.Fg, Offset(size.width / 2, 0f), Offset(size.width * 0.85f, size.height * 0.4f), s, StrokeCap.Round)
                }
            }
            T("/sdcard/" + vm.filesPath.joinToString("/"), 12.sp, Pal.Muted, mono = true)
        }
        val ids = folder.tracks.map { it.id }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp)) {
            items(folder.folders.values.toList(), key = { "d:" + it.name }) { f ->
                NodeRow(0, null, { Image(painterResource(R.drawable.folder_sound), null, Modifier.size(28.dp)) }, f.name, f.total) {
                    vm.filesPath = vm.filesPath + f.name
                }
            }
            itemsIndexed(folder.tracks, key = { _, t -> "f:${t.id}" }) { i, t ->
                TrackRow(
                    t, t.id == vm.currentId, vm.isPlaying,
                    onClick = { vm.playList(ids, i, -1) },
                    onLongClick = { vm.enqueue(t.id) },
                    title = t.fileName,
                    subtitle = t.artist,
                )
            }
        }
    }
}
