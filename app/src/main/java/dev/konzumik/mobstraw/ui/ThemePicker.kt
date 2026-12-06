package dev.konzumik.mobstraw.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.konzumik.mobstraw.MainViewModel
import dev.konzumik.mobstraw.R
import dev.konzumik.mobstraw.ThemeBg
import dev.konzumik.mobstraw.ThemeSource
import dev.konzumik.mobstraw.coda.Lab

/** Settings → Colors: where the colours come from, a live preview, and the picker for Custom. */
@Composable
fun ColorSettings(vm: MainViewModel) {
    Section(stringResource(R.string.settings_colors))
    ThemePreview()
    val noWallpaperColors = stringResource(R.string.toast_wallpaper_colors_android12)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ThemeSource.entries.forEach { s ->
            val enabled = s != ThemeSource.System || dynamicColorsAvailable
            val selected = vm.themeSource == s
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) Pal.Accent else Pal.Raise)
                    .clickable {
                        if (enabled) vm.updateTheme(s) else vm.toast(noWallpaperColors)
                    }
                    .alpha(if (enabled) 1f else 0.4f)
                    .padding(top = 10.dp, bottom = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Orb(rememberScheme(vm, s), 24.dp, selected)
                Spacer(Modifier.height(6.dp))
                T(stringResource(s.title), 12.5.sp, if (selected) Color.White else Pal.Fg, weight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
    T(
        stringResource(
            when (vm.themeSource) {
                ThemeSource.Strawberry -> R.string.theme_strawberry_hint
                ThemeSource.System -> R.string.theme_wallpaper_hint
                ThemeSource.Cover -> R.string.theme_cover_hint
                ThemeSource.Custom -> R.string.theme_custom_hint
            },
        ),
        12.sp,
        Pal.Dim,
    )
    AnimatedVisibility(
        vm.themeSource == ThemeSource.Custom,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        CustomColors(vm)
    }
}

/** A scheme at a glance, like Android's wallpaper colour choices: accent on top, sidebar and analyzer colours below. */
@Composable
private fun Orb(scheme: Scheme, size: Dp, selected: Boolean) {
    Canvas(Modifier.size(size)) {
        drawArc(scheme[Role.Accent], 180f, 180f, useCenter = true)
        drawArc(scheme[Role.SideB], 90f, 90f, useCenter = true)
        drawArc(scheme[Role.VizTop], 0f, 90f, useCenter = true)
        drawCircle(Color.White.copy(alpha = if (selected) 0.55f else 0.14f), style = Stroke(1.2.dp.toPx()))
    }
}

/** The look in miniature: a piece of the strawberry sidebar and the playing row on the list background. */
@Composable
private fun ThemePreview() {
    Row(
        Modifier
            .fillMaxWidth()
            .height(72.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, Pal.Line, RoundedCornerShape(14.dp))
            .background(Pal.Bg),
    ) {
        Box(Modifier.width(58.dp).fillMaxHeight().navBackground(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.padding(start = 6.dp).fillMaxWidth().height(44.dp)
                    .clip(RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp))
                    .background(Pal.ActiveBg),
                contentAlignment = Alignment.Center,
            ) {
                Image(painterResource(R.drawable.strawberry), null, Modifier.size(26.dp))
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), verticalArrangement = Arrangement.Center) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.verticalGradient(listOf(Pal.AccentTop, Pal.AccentBottom)))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                T("▶", 10.sp, Color.White)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    T(stringResource(R.string.theme_preview_title), 13.sp, weight = FontWeight.Medium)
                    T(stringResource(R.string.theme_preview_subtitle), 11.sp, Pal.OnAccent)
                }
                T("3:41", 12.sp, weight = FontWeight.Medium)
            }
            Spacer(Modifier.height(8.dp))
            Canvas(Modifier.fillMaxWidth().height(4.dp).padding(horizontal = 4.dp)) {
                val y = size.height / 2
                drawLine(Pal.Track, Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
                drawLine(Pal.Accent, Offset(0f, y), Offset(size.width * 0.38f, y), size.height, StrokeCap.Round)
            }
        }
    }
}

/** Hand-picked accents around the wheel; the first is Strawberry's red, the last a graphite grey. */
private val SWATCHES = longArrayOf(
    0xFFC42633, 0xFFE0533A, 0xFFE07B12, 0xFFC99A06, 0xFF7FA82A, 0xFF2E9E5B, 0xFF11998E,
    0xFF0E93C4, 0xFF2F6FE4, 0xFF5457D6, 0xFF7C4DDB, 0xFFB23ACF, 0xFFD63F8C, 0xFF6E6A70,
)

/** Lightness the hue and saturation bars pick at; the scheme then tunes it for contrast. */
private const val PICK_L = 0.6f

private fun deg(rad: Float) = ((Math.toDegrees(rad.toDouble()) + 360) % 360).toFloat()

private fun rad(deg: Float) = Math.toRadians(deg.toDouble()).toFloat()

/** The most saturated colour of this lightness and hue that sRGB can show. */
private fun maxChroma(l: Float, hue: Float) = Lab.lch(l, 0.4f, rad(hue)).intoGamut().chroma

private fun picked(hue: Float, sat: Float) = Lab.lch(PICK_L, sat * maxChroma(PICK_L, hue), rad(hue)).intoGamut().toColor()

@Composable
private fun CustomColors(vm: MainViewModel) {
    val accent = Color(vm.themeAccent)
    val lab = accent.lab()
    var hue by remember { mutableFloatStateOf(if (lab.chroma > 0.02f) deg(lab.hue) else 290f) }
    // kept apart from the colour, so sliding the hue through yellows (little room for chroma there) doesn't eat the saturation
    var sat by remember { mutableFloatStateOf((lab.chroma / maxChroma(PICK_L, hue)).coerceIn(0f, 1f)) }
    fun choose(c: Color) {
        vm.updateThemeAccent(c.toArgb())
        val l = c.lab()
        if (l.chroma > 0.02f) hue = deg(l.hue) // a grey has no hue: the bar stays where it was
        sat = (l.chroma / maxChroma(PICK_L, hue)).coerceIn(0f, 1f)
    }
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SWATCHES.toList().chunked(7).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { v ->
                    val c = Color(v)
                    val selected = c.toArgb() == vm.themeAccent
                    Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier
                                .fillMaxSize(0.86f)
                                .clip(CircleShape)
                                .border(2.dp, if (selected) Pal.Fg else Color.Transparent, CircleShape)
                                .clickable { choose(c) }
                                .semantics { contentDescription = "#%06X".format(v and 0xFFFFFF) }
                                .padding(if (selected) 4.dp else 0.dp)
                                .clip(CircleShape)
                                .background(c),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) T("✓", 14.sp, Color.White, weight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        val hueLabel = stringResource(R.string.theme_hue)
        T(hueLabel, 13.sp, Pal.Muted)
        val hues = remember { List(13) { Lab.lch(0.66f, 0.16f, rad(it * 30f)).intoGamut().toColor() } }
        GradientBar(Brush.horizontalGradient(hues), hue / 360f, accent, hueLabel) { f ->
            hue = f * 360f
            sat = sat.coerceAtLeast(0.15f) // dragging the hue of a grey should show some colour
            vm.updateThemeAccent(picked(hue, sat).toArgb())
        }

        val satLabel = stringResource(R.string.theme_saturation)
        T(satLabel, 13.sp, Pal.Muted)
        val sats = List(6) { picked(hue, it / 5f) }
        GradientBar(Brush.horizontalGradient(sats), sat, accent, satLabel) { f ->
            sat = f
            vm.updateThemeAccent(picked(hue, f).toArgb())
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(accent).border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape))
            HexField(vm.themeAccent, Modifier.weight(1f)) { choose(Color(it)) }
        }

        T(stringResource(R.string.theme_background), 13.sp, Pal.Muted)
        Chips(ThemeBg.entries.map { stringResource(it.title) }, vm.themeBg.ordinal) { vm.updateThemeBg(ThemeBg.entries[it]) }
    }
}

/** A rounded colour strip with a thumb: tap or drag anywhere on it. */
@Composable
private fun GradientBar(brush: Brush, fraction: Float, thumb: Color, label: String, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                val r = size.height / 2f
                fun at(x: Float) = ((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                detectTapGestures { change(at(it.x)) }
            }
            .pointerInput(Unit) {
                val r = size.height / 2f
                fun at(x: Float) = ((x - r) / (size.width - 2 * r)).coerceIn(0f, 1f)
                detectHorizontalDragGestures(onDragStart = { change(at(it.x)) }) { c, _ -> change(at(c.position.x)) }
            },
    ) {
        val r = size.height / 2
        val barH = size.height * 0.56f
        drawRoundRect(
            brush,
            Offset(0f, (size.height - barH) / 2),
            Size(size.width, barH),
            CornerRadius(barH / 2),
        )
        val x = r + (size.width - 2 * r) * fraction.coerceIn(0f, 1f)
        drawCircle(Color.Black.copy(alpha = 0.35f), r, Offset(x, r + 1.dp.toPx()))
        drawCircle(Color.White, r - 1.dp.toPx(), Offset(x, r))
        drawCircle(thumb, r - 4.dp.toPx(), Offset(x, r))
    }
}

/** Six hex digits; the colour applies as soon as all six are there. */
@Composable
private fun HexField(argb: Int, modifier: Modifier, onColor: (Int) -> Unit) {
    val focusManager = LocalFocusManager.current
    var text by remember(argb) { mutableStateOf("%06X".format(argb and 0xFFFFFF)) }
    Row(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Pal.Bg)
            .border(1.dp, Pal.Edge, RoundedCornerShape(6.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T("#", 14.sp, Pal.Dim, mono = true)
        Spacer(Modifier.width(4.dp))
        BasicTextField(
            text,
            { s ->
                text = s.uppercase().filter { it in "0123456789ABCDEF" }.take(6)
                if (text.length == 6) onColor(0xFF000000.toInt() or text.toInt(16))
            },
            Modifier.weight(1f),
            singleLine = true,
            textStyle = TextStyle(color = Pal.Fg, fontSize = 14.sp, fontFamily = FontFamily.Monospace),
            cursorBrush = SolidColor(Pal.Accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        )
    }
}
