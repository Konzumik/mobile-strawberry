package dev.konzumik.mobstraw.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.konzumik.mobstraw.ListBackground
import dev.konzumik.mobstraw.MainViewModel
import dev.konzumik.mobstraw.R
import dev.konzumik.mobstraw.Tab
import dev.konzumik.mobstraw.coda.MiniViz

@Composable
fun MobstrawApp(vm: MainViewModel) {
    val land = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    BackHandler(vm.showSync || vm.showSettings) {
        vm.showSync = false
        vm.showSettings = false
    }
    Box(Modifier.fillMaxSize().background(Pal.Bg)) {
        // Coda turned sideways takes the whole screen; back or rotating returns to the app.
        if (land && vm.tab == Tab.Coda) CodaScreen(vm, fullscreen = true)
        else Column(Modifier.fillMaxSize()) {
            TopBar(vm)
            if (land) {
                // Landscape: the sidebar goes back to the left, like on the PC.
                Row(Modifier.weight(1f)) {
                    SideNav(vm)
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.weight(1f).windowInsetsPadding(sideInsets.only(WindowInsetsSides.End))) { Screen(vm, true) }
                        MiniPlayer(vm, true, Modifier.windowInsetsPadding(sideInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.End)))
                    }
                }
            } else {
                Box(Modifier.weight(1f)) { Screen(vm, false) }
                MiniPlayer(vm, false)
                BottomNav(vm)
            }
        }
        Toast(vm.toastText, land)
        if (vm.showSync) SyncSheet(vm)
        if (vm.showSettings) SettingsSheet(vm)
    }
}

/** System bars and the camera cutout, which sit at the sides in landscape. */
private val sideInsets: WindowInsets
    @Composable get() = WindowInsets.navigationBars.union(WindowInsets.displayCutout)

@Composable
private fun Screen(vm: MainViewModel, land: Boolean) = when (vm.tab) {
    Tab.Context -> NowPlayingScreen(vm, land)
    Tab.Library -> LibraryScreen(vm)
    Tab.Queue -> QueueScreen(vm)
    Tab.Playlists -> PlaylistsScreen(vm, land)
    Tab.Files -> FilesScreen(vm)
    Tab.Coda -> CodaScreen(vm, fullscreen = false)
}

@Composable
private fun TopBar(vm: MainViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Pal.Panel)
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)))
            .height(48.dp)
            .bottomLine()
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.strawberry), null, Modifier.size(26.dp))
        Spacer(Modifier.width(10.dp))
        T(stringResource(vm.tab.title), 17.sp, modifier = Modifier.weight(1f), weight = FontWeight.SemiBold)
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Pal.Raise)
                .clickable(onClickLabel = stringResource(R.string.sync_with_pc)) { vm.showSync = true }
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (vm.sync != null) Pal.Online else Pal.Dim))
            Spacer(Modifier.width(6.dp))
            T(stringResource(R.string.pc_status, vm.sync?.short ?: stringResource(R.string.pc_no_sync)), 12.sp, Pal.Muted)
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = stringResource(R.string.settings)) { vm.showSettings = true },
            contentAlignment = Alignment.Center,
        ) {
            Image(painterResource(R.drawable.configure), null, Modifier.size(22.dp))
        }
        Box(
            Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = stringResource(R.string.search), onClick = vm::requestSearch),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(20.dp)) {
                val w = size.width
                drawCircle(Pal.Muted, w * 0.3f, Offset(w * 0.42f, w * 0.42f), style = Stroke(2.dp.toPx()))
                drawLine(Pal.Muted, Offset(w * 0.64f, w * 0.64f), Offset(w * 0.92f, w * 0.92f), 2.4.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

/** Strawberry's red sidebar: gradient plus a faint tiled strawberry pattern. */
@Composable
internal fun Modifier.navBackground(): Modifier {
    val tile = ImageBitmap.imageResource(R.drawable.strawberry_tile)
    val pattern = remember(tile) { ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated)) }
    return background(Brush.verticalGradient(listOf(Pal.SideA, Pal.SideB))).drawBehind { drawRect(pattern, alpha = 0.1f) }
}

@Composable
private fun BottomNav(vm: MainViewModel) {
    Row(
        Modifier.fillMaxWidth().navBackground().windowInsetsPadding(WindowInsets.navigationBars).padding(start = 4.dp, end = 4.dp, top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Tab.entries.forEach { NavItem(it, vm.tab == it, Modifier.weight(1f), side = false) { vm.tab = it } }
    }
}

@Composable
private fun SideNav(vm: MainViewModel) {
    Column(
        Modifier
            .fillMaxHeight()
            .navBackground()
            .windowInsetsPadding(sideInsets.only(WindowInsetsSides.Start + WindowInsetsSides.Bottom))
            .width(92.dp)
            .padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Tab.entries.forEach { NavItem(it, vm.tab == it, Modifier.weight(1f).fillMaxWidth(), side = true) { vm.tab = it } }
    }
}

@Composable
private fun NavItem(tab: Tab, selected: Boolean, modifier: Modifier, side: Boolean, onClick: () -> Unit) {
    val shape = if (side) RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp) else RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (selected) Pal.ActiveBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(top = 6.dp, bottom = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(tab.icon), null, Modifier.size(if (side) 26.dp else 32.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            stringResource(tab.title),
            color = if (selected) Pal.ActiveFg else Color.White,
            fontSize = if (side) 10.5.sp else 11.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            style = if (selected) TextStyle.Default else TextStyle(shadow = Shadow(Color(0x99000000), Offset(0f, 2f), 4f)),
        )
    }
}

@Composable
private fun BoxScope.Toast(text: String?, land: Boolean) {
    var last by remember { mutableStateOf("") }
    if (text != null) last = text
    AnimatedVisibility(
        text != null,
        Modifier.align(Alignment.BottomCenter).padding(bottom = if (land) 84.dp else 210.dp, start = 24.dp, end = 24.dp),
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Box(
            Modifier
                .widthIn(max = 360.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Pal.ToastBg)
                .border(1.dp, Pal.ToastEdge, RoundedCornerShape(8.dp))
                .padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            T(last, 13.sp)
        }
    }
}

@Composable
private fun BoxScope.SyncSheet(vm: MainViewModel) {
    val info = vm.sync
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable(remember { MutableInteractionSource() }, null) { vm.showSync = false },
    )
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .widthIn(max = 600.dp)
            .fillMaxWidth()
            .heightIn(max = 560.dp)
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(Pal.Panel)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 22.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(RoundedCornerShape(4.dp)).background(Pal.Handle))
        Spacer(Modifier.height(14.dp))
        T(stringResource(R.string.sync_with_pc), 17.sp, weight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(
            if (info == null) stringResource(R.string.sync_never) else stringResource(R.string.sync_last, info.short),
            color = Pal.Muted, fontSize = 12.5.sp, lineHeight = 19.sp,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat("${vm.library.tracks.size}", pluralStringResource(R.plurals.stat_tracks_on_phone, vm.library.tracks.size), Modifier.weight(1f))
            Stat("${info?.playlists ?: 0}", pluralStringResource(R.plurals.stat_playlists_from_strawberry, info?.playlists ?: 0), Modifier.weight(1f))
            Stat(info?.let { "${it.found}/${it.total}" } ?: "—", stringResource(R.string.stat_found), Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        vm.playlists.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T(p.name, 13.5.sp, weight = FontWeight.Medium)
                    T(stringResource(R.string.playlist_on_phone, tracksLabel(p.trackIds.size), p.total), 11.5.sp, Pal.Dim)
                }
            }
        }
    }
}

/** Settings: the app's colours, the playlist background (like Strawberry's), the little analyzer, lyrics in Coda. */
@Composable
private fun BoxScope.SettingsSheet(vm: MainViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::setCustomBackground) }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable(remember { MutableInteractionSource() }, null) { vm.showSettings = false },
    )
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .widthIn(max = 600.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
            .background(Pal.Panel)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(40.dp, 4.dp).clip(RoundedCornerShape(4.dp)).background(Pal.Handle))
        T(stringResource(R.string.settings), 17.sp, weight = FontWeight.SemiBold)

        ColorSettings(vm)

        Section(stringResource(R.string.settings_list_background))
        Chips(ListBackground.entries.map { stringResource(it.title) }, vm.listBackground.ordinal) { i ->
            val b = ListBackground.entries[i]
            if (b == ListBackground.Custom && vm.customBackground == null) pick() else vm.updateBackground(b)
        }
        if (vm.listBackground == ListBackground.Custom) {
            T(stringResource(R.string.pick_another_image), 13.sp, Pal.Accent, Modifier.clip(RoundedCornerShape(4.dp)).clickable(onClick = ::pick).padding(vertical = 4.dp))
        }
        if (vm.listBackground != ListBackground.None) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(stringResource(R.string.opacity), 13.sp, Pal.Muted, Modifier.width(110.dp))
                Slider(
                    vm.backgroundAlpha,
                    vm::updateBackgroundAlpha,
                    Modifier.weight(1f),
                    valueRange = 0.03f..0.4f,
                    colors = SliderDefaults.colors(thumbColor = Pal.Fg, activeTrackColor = Pal.Accent, inactiveTrackColor = Pal.Track),
                )
            }
        }

        Section(stringResource(R.string.settings_player_visualizer))
        Chips(MiniViz.entries.map { stringResource(it.title) }, vm.miniViz.ordinal) { vm.updateMiniViz(MiniViz.entries[it]) }
        T(stringResource(R.string.settings_or_tap), 12.sp, Pal.Dim)

        Section("Coda")
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { vm.updateCodaLyrics(!vm.codaLyrics) }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                T(stringResource(R.string.settings_coda_lyrics), 14.sp)
                T(stringResource(R.string.settings_coda_lyrics_hint), 12.sp, Pal.Dim)
            }
            Switch(
                vm.codaLyrics,
                vm::updateCodaLyrics,
                colors = SwitchDefaults.colors(checkedTrackColor = Pal.Accent, checkedThumbColor = Color.White, uncheckedTrackColor = Pal.Track),
            )
        }
    }
}

@Composable
internal fun Section(title: String) {
    T(title.uppercase(), 11.sp, Pal.Dim, Modifier.padding(top = 8.dp), letterSpacing = 0.08.em)
}

@Composable
internal fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { i, o ->
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (i == selected) Pal.Accent else Pal.Raise)
                    .clickable { onSelect(i) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                T(o, 13.sp, if (i == selected) Color.White else Pal.Fg)
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(8.dp)).background(Pal.Raise).padding(10.dp)) {
        T(value, 17.sp, mono = true, weight = FontWeight.SemiBold)
        T(label, 11.sp, Pal.Muted, maxLines = 2)
    }
}

@Composable
fun PermissionScreen(onAsk: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Pal.Bg).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.drawable.strawberry_big), null, Modifier.size(120.dp))
        Spacer(Modifier.height(18.dp))
        T(stringResource(R.string.app_name), 26.sp, weight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.permission_text),
            color = Pal.Muted, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(22.dp))
        Box(
            Modifier.clip(RoundedCornerShape(8.dp)).background(Pal.Accent).clickable(onClick = onAsk).padding(horizontal = 22.dp, vertical = 12.dp),
        ) {
            T(stringResource(R.string.permission_grant), 15.sp, Color.White, weight = FontWeight.SemiBold)
        }
    }
}
