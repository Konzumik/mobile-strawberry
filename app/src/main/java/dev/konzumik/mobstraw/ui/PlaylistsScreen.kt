package dev.konzumik.mobstraw.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.konzumik.mobstraw.ListBackground
import dev.konzumik.mobstraw.MainViewModel
import dev.konzumik.mobstraw.R
import dev.konzumik.mobstraw.Tab
import dev.konzumik.mobstraw.data.Playlist
import dev.konzumik.mobstraw.data.Track
import kotlinx.coroutines.launch

@Composable
fun PlaylistsScreen(vm: MainViewModel, land: Boolean) {
    val pls = vm.playlists
    if (pls.isEmpty()) {
        Empty(R.drawable.view_media_playlist, "Плейлистов пока нет.")
        return
    }
    val index = vm.viewPl.coerceIn(pls.indices)
    val pl = pls[index]
    val filter = vm.playlistFilter.trim()
    /** Positions in the playlist that pass the filter. */
    val shown = remember(pl, vm.library, filter) {
        val words = filter.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) pl.trackIds.indices.toList()
        else pl.trackIds.indices.filter { vm.library.byId[pl.trackIds[it]]?.matches(words) == true }
    }
    val focus = remember { FocusRequester() }
    val filterRow = !land && (vm.playlistFilterOpen || vm.playlistFilter.isNotEmpty())
    LaunchedEffect(vm.searchFocus) {
        if (vm.searchFocus == Tab.Playlists) {
            focus.requestFocus()
            vm.searchFocused()
        }
    }
    BackHandler((vm.playlistFilterOpen || vm.playlistFilter.isNotEmpty()) && !vm.showSync && !vm.showSettings) { vm.closePlaylistFilter() }
    Column(Modifier.fillMaxSize()) {
        TabBar(vm, pls, index)
        Toolbar(vm, pl, shown, if (land) focus else null)
        if (filterRow) {
            Box(Modifier.fillMaxWidth().background(Pal.Bg).bottomLine().padding(horizontal = 8.dp, vertical = 6.dp)) {
                SearchField(
                    vm.playlistFilter, { vm.playlistFilter = it }, "Фильтр: ${pl.name}", focus, Modifier.fillMaxWidth(),
                    alwaysClear = true, onClear = vm::closePlaylistFilter,
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            ListBackdrop(vm)
            key(index) {
                when {
                    pl.trackIds.isEmpty() -> Empty(R.drawable.view_media_playlist, "В этом плейлисте нет треков, которые лежат на телефоне.")
                    shown.isEmpty() -> Empty(R.drawable.view_media_playlist, "Ничего не нашлось по «$filter»")
                    land -> PlaylistTable(vm, pl, index, shown)
                    else -> PlaylistList(vm, pl, index, shown)
                }
            }
        }
    }
}

/** Like Strawberry's playlist filter: every word has to be in the title, artist, album, album artist or be the year. */
private fun Track.matches(words: List<String>) = words.all { w ->
    title.contains(w, true) || artist.contains(w, true) || album.contains(w, true) || albumArtist.contains(w, true) || year.toString() == w
}

/** Behind the list: the strawberry in the corner, the blurred cover of what's playing, your own picture, or nothing. */
@Composable
private fun BoxScope.ListBackdrop(vm: MainViewModel) {
    val alpha = vm.backgroundAlpha
    when (vm.listBackground) {
        ListBackground.Strawberry -> Image(
            painterResource(R.drawable.strawberry_big), null,
            Modifier.align(Alignment.BottomEnd).offset(x = 50.dp, y = (-6).dp).size(300.dp).alpha(alpha),
        )
        ListBackground.Cover -> vm.cover?.let {
            Image(it, null, Modifier.fillMaxSize().blur(14.dp).alpha(alpha), contentScale = ContentScale.Crop)
        }
        ListBackground.Custom -> vm.customBackground?.let {
            Image(it, null, Modifier.fillMaxSize().alpha(alpha), contentScale = ContentScale.Crop)
        }
        ListBackground.None -> {}
    }
}

/** Playlist tabs like Strawberry's: star, name, close box, and the ◀ ▶ scroll buttons on the right. */
@Composable
private fun TabBar(vm: MainViewModel, pls: List<Playlist>, selected: Int) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(selected) {
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == selected }
        if (item == null || item.offset < 0 || item.offset + item.size > state.layoutInfo.viewportEndOffset) state.animateScrollToItem(selected)
    }
    Row(Modifier.fillMaxWidth().background(Pal.Panel).bottomLine(), verticalAlignment = Alignment.Bottom) {
        LazyRow(
            Modifier.weight(1f),
            state = state,
            contentPadding = PaddingValues(start = 6.dp, end = 2.dp, top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(pls) { i, p -> PlTab(p, i == selected, i == vm.playingPl) { vm.viewPl = i } }
        }
        Row(Modifier.padding(start = 2.dp, end = 6.dp, bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            val step = { state.layoutInfo.viewportSize.width * 0.6f }
            Arrow("◀", "Вкладки левее", state.canScrollBackward) { scope.launch { state.animateScrollBy(-step()) } }
            Arrow("▶", "Вкладки правее", state.canScrollForward) { scope.launch { state.animateScrollBy(step()) } }
        }
    }
}

@Composable
private fun PlTab(p: Playlist, selected: Boolean, playing: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp)
    Row(
        Modifier
            .widthIn(max = 168.dp)
            .clip(shape)
            .background(if (selected) Pal.Bg else Color(0xFF120D0F))
            .border(1.dp, if (selected) Color(0xFF3A2C2F) else Pal.Line, shape)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("★", color = if (p.favorite) Pal.Gold else Color(0xFFB9B1B2), fontSize = 14.sp)
        if (playing) Text("▶", color = Pal.Fg, fontSize = 9.sp)
        T(p.name, 13.sp, if (selected) Pal.Fg else Pal.Muted, Modifier.weight(1f, fill = false))
        Canvas(Modifier.size(14.dp).clip(RoundedCornerShape(2.dp)).background(if (selected) Color(0xFFE0442F) else Color(0xFF57504F))) {
            val a = size.width * 0.3f
            val b = size.width - a
            val w = 1.4.dp.toPx()
            drawLine(Color(0xFFEEE8E8), Offset(a, a), Offset(b, b), w, StrokeCap.Round)
            drawLine(Color(0xFFEEE8E8), Offset(b, a), Offset(a, b), w, StrokeCap.Round)
        }
    }
}

@Composable
private fun Arrow(glyph: String, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(24.dp, 30.dp)
            .alpha(if (enabled) 1f else 0.3f)
            .clip(RoundedCornerShape(3.dp))
            .background(Color(0xFF2B2426))
            .border(1.dp, Color(0xFF3D3236), RoundedCornerShape(3.dp))
            .clickable(enabled = enabled, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, color = Color(0xFFDDD4D5), fontSize = 11.sp)
    }
}

/** Strawberry's playlist toolbar; in landscape the filter box sits in it like on the PC, [focus] is its focus. */
@Composable
private fun Toolbar(vm: MainViewModel, pl: Playlist, shown: List<Int>, focus: FocusRequester?) {
    val total = remember(pl, vm.library, shown) { shown.sumOf { vm.library.byId[pl.trackIds[it]]?.durationMs ?: 0 } }
    val count = if (shown.size == pl.trackIds.size) tracksLabel(shown.size) else "${shown.size} из ${tracksLabel(pl.trackIds.size)}"
    Row(
        Modifier.fillMaxWidth().background(Pal.Bg).bottomLine().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            R.drawable.document_new, R.drawable.document_open, R.drawable.document_save,
            R.drawable.edit_clear_list, R.drawable.edit_undo, R.drawable.edit_redo,
        ).forEach { icon ->
            Box(
                Modifier.size(32.dp, 30.dp).clip(RoundedCornerShape(4.dp)).clickable { vm.toast("Это будет позже") },
                contentAlignment = Alignment.Center,
            ) {
                Image(painterResource(icon), null, Modifier.size(22.dp))
            }
        }
        if (focus != null) {
            SearchField(
                vm.playlistFilter, { vm.playlistFilter = it }, "Фильтр списка", focus,
                Modifier.weight(1f).padding(horizontal = 12.dp), height = 30.dp, onClear = vm::closePlaylistFilter,
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        T("$count - [ ${fmt(total)} ]", 11.5.sp, Pal.Muted, mono = true)
    }
}

@Composable
private fun PlaylistList(vm: MainViewModel, pl: Playlist, index: Int, shown: List<Int>) {
    val state = rememberLazyListState()
    LaunchedEffect(vm.playlistFilter.trim()) {
        val i = shown.indexOfFirst { pl.trackIds[it] == vm.currentId }
        state.scrollToItem(if (i >= 0 && vm.playingPl == index) (i - 5).coerceAtLeast(0) else 0)
    }
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp)) {
        items(shown) { i ->
            val id = pl.trackIds[i]
            val t = vm.library.byId[id] ?: return@items
            TrackRow(
                t,
                current = id == vm.currentId && vm.playingPl == index,
                playing = vm.isPlaying,
                onClick = { vm.playList(pl.trackIds, i, index) },
                onLongClick = { vm.enqueue(id) },
            )
        }
    }
}

private val columns = listOf(
    "Трек" to 48.dp, "Название" to 250.dp, "Артист" to 170.dp, "Альбом" to 190.dp, "Год" to 56.dp,
    "Длина" to 60.dp, "Частота" to 86.dp, "Разрядность" to 104.dp, "Битрейт" to 86.dp, "Тип файла" to 90.dp, "Прослуш." to 86.dp,
)
private val numeric = setOf(0, 4, 5, 6, 7, 8, 10)

/** Landscape: the full table with every column, like the playlist on the PC. */
@Composable
private fun PlaylistTable(vm: MainViewModel, pl: Playlist, index: Int, shown: List<Int>) {
    val haptic = LocalHapticFeedback.current
    val state = rememberLazyListState()
    LaunchedEffect(vm.playlistFilter.trim()) {
        val i = shown.indexOfFirst { pl.trackIds[it] == vm.currentId }
        state.scrollToItem(if (i >= 0 && vm.playingPl == index) (i - 5).coerceAtLeast(0) else 0)
    }
    Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
        Column(Modifier.width(columns.fold(0.dp) { a, c -> a + c.second })) {
            Row(Modifier.fillMaxWidth().background(Pal.Panel).bottomLine()) {
                columns.forEach { (name, w) ->
                    T(name, 12.5.sp, Color(0xFFCFC6C7), Modifier.width(w).padding(horizontal = 8.dp, vertical = 4.dp), weight = FontWeight.Medium)
                }
            }
            LazyColumn(Modifier.fillMaxSize(), state) {
                items(shown) { i ->
                    val id = pl.trackIds[i]
                    val t = vm.library.byId[id] ?: return@items
                    val x = vm.extras[id]
                    val cur = id == vm.currentId && vm.playingPl == index
                    val cells = listOf(
                        if (cur) "▶" else t.trackNo.takeIf { it > 0 }?.toString() ?: "",
                        t.title, t.artist, t.album,
                        t.year.takeIf { it > 0 }?.toString() ?: "",
                        t.len(),
                        x?.sampleRate?.takeIf { it > 0 }?.let { "$it Гц" } ?: "",
                        x?.bitDepth?.takeIf { it > 0 }?.let { "$it Бит" } ?: "",
                        t.bitrateKbps.takeIf { it > 0 }?.let { "$it кб/с" } ?: "",
                        t.format,
                        x?.plays?.toString() ?: "",
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(24.dp)
                            .then(
                                if (cur) Modifier.clip(RoundedCornerShape(10.dp))
                                    .background(Brush.verticalGradient(listOf(Color(0xFFC82E3A), Color(0xFFA01A25))))
                                else Modifier,
                            )
                            .combinedClickable(onClick = { vm.playList(pl.trackIds, i, index) }, onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                vm.enqueue(id)
                            }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        cells.forEachIndexed { c, s ->
                            T(
                                s, 12.5.sp, if (cur) Color.White else Pal.Fg,
                                Modifier.width(columns[c].second).padding(horizontal = 8.dp),
                                align = if (c in numeric) TextAlign.End else TextAlign.Start,
                            )
                        }
                    }
                }
            }
        }
    }
}
