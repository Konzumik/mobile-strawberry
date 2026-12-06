package dev.konzumik.mobstraw.ui

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import dev.konzumik.mobstraw.MainViewModel
import dev.konzumik.mobstraw.ThemeBg
import dev.konzumik.mobstraw.ThemeSource
import dev.konzumik.mobstraw.coda.Lab
import kotlin.math.max
import kotlin.math.min

/**
 * Every colour the UI paints with, by job. The Strawberry values are the ones picked off the Strawberry desktop theme
 * (near-black list, red sidebar, red pill for the playing row); every other scheme is built from them.
 */
enum class Role(val strawberry: Long, val kind: Kind) {
    Bg(0xFF0F0B0C, Kind.Surface),
    Panel(0xFF161012, Kind.Surface),
    Raise(0xFF1F1719, Kind.Surface),
    Fg(0xFFE9E1E2, Kind.Surface),
    Muted(0xFFA3979A, Kind.Surface),
    Dim(0xFF6F6466, Kind.Surface),
    Line(0xFF2A2023, Kind.Surface),
    Accent(0xFFC42633, Kind.Accent),
    AccentTop(0xFFD0303C, Kind.Accent),
    AccentBottom(0xFFA51A26, Kind.Accent),
    OnAccent(0xFFFFD9DC, Kind.Tinted),
    SideA(0xFF9A1C25, Kind.Tinted),
    SideB(0xFF5A0D13, Kind.Tinted),
    ActiveBg(0xFFE7D8DA, Kind.Tinted),
    ActiveFg(0xFF2A1114, Kind.Tinted),
    Gold(0xFFF4C542, Kind.Fixed),
    Online(0xFF3CCF6A, Kind.Fixed),
    Edge(0xFF3A2D30, Kind.Surface),
    ToastBg(0xFF2A1E21, Kind.Surface),
    ToastEdge(0xFF45343A, Kind.Surface),
    Handle(0xFF5A4A4D, Kind.Surface),
    Track(0xFF3A2E31, Kind.Surface),
    ThumbRim(0xFF2B2124, Kind.Surface),
    Thumb(0xFFD8CFD0, Kind.Surface),
    VizTop(0xFFFF6B76, Kind.Accent),
    VizMid(0xFFB51F2B, Kind.Accent),
    VizLow(0xFF5E0F16, Kind.Accent),
    VizPeak(0xFFFF9AA2, Kind.Accent),
    Lyrics(0xFFD4CACA, Kind.Surface),
    TabOff(0xFF120D0F, Kind.Surface),
    TabEdge(0xFF3A2C2F, Kind.Surface),
    StarOff(0xFFB9B1B2, Kind.Surface),
    CloseOn(0xFFE0442F, Kind.Accent),
    CloseOff(0xFF57504F, Kind.Surface),
    CloseX(0xFFEEE8E8, Kind.Surface),
    ArrowBg(0xFF2B2426, Kind.Surface),
    ArrowEdge(0xFF3D3236, Kind.Surface),
    ArrowFg(0xFFDDD4D5, Kind.Surface),
    Header(0xFFCFC6C7, Kind.Surface),
    RowTop(0xFFC82E3A, Kind.Accent),
    RowBottom(0xFFA01A25, Kind.Accent),
    ;

    /** How a role follows a new accent: greys only take its tint, accents its hue and lightness, fixed ones keep their meaning. */
    enum class Kind { Surface, Tinted, Accent, Fixed }
}

/** One full set of colours, a value per [Role]. Equal schemes compare equal, so a recomputed scheme doesn't restart the fade. */
@Immutable
data class Scheme(val colors: List<Color>) {
    operator fun get(r: Role) = colors[r.ordinal]

    fun lerp(to: Scheme, t: Float) = Scheme(colors.zip(to.colors) { a, b -> lerp(a, b, t) })

    companion object {
        val Strawberry = Scheme(Role.entries.map { Color(it.strawberry) })

        private val base = Role.entries.map { Color(it.strawberry).lab() }
        private val red = base[Role.Accent.ordinal]

        /**
         * The Strawberry scheme turned to another accent in OKLCh: every colour keeps its lightness and its place, the hue
         * rotates by the same angle, the saturation scales with the accent's. So the reds and the warm greys around them
         * become, say, blues and cool greys, and the Strawberry red itself gives back the Strawberry scheme.
         */
        fun seeded(seed: Lab, bg: ThemeBg = ThemeBg.Tint): Scheme = Scheme(readable(seededLabs(seed, bg)))

        private fun seededLabs(seed: Lab, bg: ThemeBg): MutableList<Lab> {
            val rot = seed.hue - red.hue
            val k = (seed.chroma / red.chroma).coerceIn(0f, 1.3f)
            val greyK = when (bg) {
                ThemeBg.Tint -> k
                ThemeBg.Neutral -> min(k, 1f) * 0.3f
                ThemeBg.Black -> min(k, 1f) * 0.5f
            }
            // the accent may be a little lighter or darker than Strawberry's red; the contrast pass below has the last word
            val dl = seed.l.coerceIn(0.45f, 0.62f) - red.l
            return Role.entries.mapIndexed { i, r ->
                val c = base[i]
                when (r.kind) {
                    Role.Kind.Fixed -> c
                    Role.Kind.Surface -> {
                        // black background: the darkest surfaces sink to pure black, borders and text stay where they were
                        val l = if (bg == ThemeBg.Black) c.l - 0.155f * ((0.36f - c.l) / 0.205f).coerceIn(0f, 1f) else c.l
                        Lab.lch(l.coerceAtLeast(0f), c.chroma * greyK, c.hue + rot).intoGamut()
                    }
                    Role.Kind.Tinted -> Lab.lch(c.l, c.chroma * k, c.hue + rot).intoGamut()
                    Role.Kind.Accent -> Lab.lch((c.l + dl).coerceIn(0.05f, 0.97f), c.chroma * k, c.hue + rot).intoGamut()
                }
            }.toMutableList()
        }

        /** Material You from the wallpaper: the main roles straight from the system's tonal palettes, the rest built around them. */
        @RequiresApi(Build.VERSION_CODES.S)
        fun system(context: Context): Scheme {
            val dark = dynamicDarkColorScheme(context)
            val light = dynamicLightColorScheme(context)
            val labs = seededLabs(light.primary.lab(), ThemeBg.Tint)
            fun set(r: Role, c: Color) = labs.set(r.ordinal, c.lab())
            set(Role.Bg, dark.surface)
            set(Role.TabOff, dark.surfaceContainerLow)
            set(Role.Panel, dark.surfaceContainer)
            set(Role.Raise, dark.surfaceContainerHigh)
            set(Role.Line, dark.surfaceContainerHighest)
            set(Role.Fg, dark.onSurface)
            set(Role.Muted, dark.onSurfaceVariant)
            set(Role.Dim, dark.outline)
            set(Role.Accent, light.primary)
            set(Role.OnAccent, light.primaryContainer)
            set(Role.SideA, dark.primaryContainer)
            set(Role.SideB, dark.onPrimary)
            set(Role.ActiveBg, light.surfaceVariant)
            set(Role.ActiveFg, light.onPrimaryContainer)
            return Scheme(readable(labs))
        }

        /** The cover's mood: its juiciest Coda colour is the accent. */
        fun cover(palette: List<Lab>): Scheme = seeded(palette.maxByOrNull { it.chroma } ?: red)

        private val accentGroup = Role.entries.filter { it.kind == Role.Kind.Accent }

        /**
         * WCAG contrast pass: body text at least 4.5:1 on what it sits on, hints and icons 3:1 (Strawberry's own grey hints
         * are ~3.1). Whatever is short gets nudged in lightness, away from its background, a step at a time.
         */
        private fun readable(labs: MutableList<Lab>): List<Color> {
            val colors = labs.mapTo(ArrayList()) { it.toColor() }
            fun lum(r: Role) = colors[r.ordinal].luminance()
            fun contrast(a: Float, b: Float) = (max(a, b) + 0.05f) / (min(a, b) + 0.05f)
            /** Moves [move] in lightness until [test] has [ratio] against [other]. */
            fun need(test: Role, other: () -> Float, ratio: Float, move: List<Role> = listOf(test)) {
                val up = lum(test) >= other()
                repeat(60) {
                    if (contrast(lum(test), other()) >= ratio) return
                    move.forEach {
                        val c = labs[it.ordinal]
                        val l = (c.l + if (up) 0.01f else -0.01f).coerceIn(0f, 1f)
                        labs[it.ordinal] = Lab.lch(l, c.chroma, c.hue).intoGamut()
                        colors[it.ordinal] = labs[it.ordinal].toColor()
                    }
                }
            }
            val white = { 1f }
            need(Role.Fg, { lum(Role.Raise) }, 7f)
            need(Role.Muted, { lum(Role.Raise) }, 4.5f)
            need(Role.Lyrics, { lum(Role.Bg) }, 4.5f)
            need(Role.Header, { lum(Role.Panel) }, 4.5f)
            need(Role.ArrowFg, { lum(Role.ArrowBg) }, 4.5f)
            need(Role.Dim, { lum(Role.Raise) }, 3f)
            need(Role.StarOff, { lum(Role.TabOff) }, 3f)
            need(Role.Thumb, { lum(Role.ThumbRim) }, 3f)
            // the playing row: title in Fg, ▶ and the landscape table in white, subtitle in OnAccent
            need(Role.Accent, { lum(Role.Fg) }, 4.5f, accentGroup)
            need(Role.AccentTop, white, 4.5f, accentGroup)
            need(Role.RowTop, white, 4.5f, listOf(Role.RowTop, Role.RowBottom))
            need(Role.OnAccent, { lum(Role.Accent) }, 4.5f)
            need(Role.Accent, { lum(Role.Bg) }, 2f, accentGroup) // the pill and the seek bar must stand out of the list
            need(Role.SideA, white, 4.5f, listOf(Role.SideA, Role.SideB))
            need(Role.ActiveFg, { lum(Role.ActiveBg) }, 4.5f)
            need(Role.CloseOn, { lum(Role.CloseX) }, 3f)
            return colors
        }
    }
}

fun Color.lab(): Lab {
    val v = toArgb()
    return Lab.rgb(v shr 16 and 0xFF, v shr 8 and 0xFF, v and 0xFF)
}

/** Material You needs Android 12. */
val dynamicColorsAvailable get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** The scheme the settings ask for right now. */
fun schemeFor(context: Context, source: ThemeSource, palette: List<Lab>, accent: Int, bg: ThemeBg): Scheme = when (source) {
    ThemeSource.Strawberry -> Scheme.Strawberry
    ThemeSource.System -> if (dynamicColorsAvailable) Scheme.system(context) else Scheme.Strawberry
    ThemeSource.Cover -> Scheme.cover(palette)
    ThemeSource.Custom -> Scheme.seeded(Color(accent).lab(), bg)
}

@Composable
fun rememberScheme(vm: MainViewModel, source: ThemeSource = vm.themeSource): Scheme {
    val context = LocalContext.current
    val palette = if (source == ThemeSource.Cover) vm.palette else null
    val accent = if (source == ThemeSource.Custom) vm.themeAccent else 0
    val bg = if (source == ThemeSource.Custom) vm.themeBg else ThemeBg.Tint
    return remember(source, palette, accent, bg) { schemeFor(context, source, palette.orEmpty(), accent, bg) }
}

/**
 * The colours the whole UI reads. Backed by one snapshot state, so composables and draw blocks that read a colour
 * follow every change, including the frames of the fade between two schemes.
 */
object Pal {
    var scheme by mutableStateOf(Scheme.Strawberry)

    val Bg: Color get() = scheme[Role.Bg]
    val Panel: Color get() = scheme[Role.Panel]
    val Raise: Color get() = scheme[Role.Raise]
    val Fg: Color get() = scheme[Role.Fg]
    val Muted: Color get() = scheme[Role.Muted]
    val Dim: Color get() = scheme[Role.Dim]
    val Line: Color get() = scheme[Role.Line]
    val Accent: Color get() = scheme[Role.Accent]
    val AccentTop: Color get() = scheme[Role.AccentTop]
    val AccentBottom: Color get() = scheme[Role.AccentBottom]
    val OnAccent: Color get() = scheme[Role.OnAccent]
    val SideA: Color get() = scheme[Role.SideA]
    val SideB: Color get() = scheme[Role.SideB]
    val ActiveBg: Color get() = scheme[Role.ActiveBg]
    val ActiveFg: Color get() = scheme[Role.ActiveFg]
    val Gold: Color get() = scheme[Role.Gold]
    val Online: Color get() = scheme[Role.Online]
    val Edge: Color get() = scheme[Role.Edge]
    val ToastBg: Color get() = scheme[Role.ToastBg]
    val ToastEdge: Color get() = scheme[Role.ToastEdge]
    val Handle: Color get() = scheme[Role.Handle]
    val Track: Color get() = scheme[Role.Track]
    val ThumbRim: Color get() = scheme[Role.ThumbRim]
    val Thumb: Color get() = scheme[Role.Thumb]
    val VizTop: Color get() = scheme[Role.VizTop]
    val VizMid: Color get() = scheme[Role.VizMid]
    val VizLow: Color get() = scheme[Role.VizLow]
    val VizPeak: Color get() = scheme[Role.VizPeak]
    val Lyrics: Color get() = scheme[Role.Lyrics]
    val TabOff: Color get() = scheme[Role.TabOff]
    val TabEdge: Color get() = scheme[Role.TabEdge]
    val StarOff: Color get() = scheme[Role.StarOff]
    val CloseOn: Color get() = scheme[Role.CloseOn]
    val CloseOff: Color get() = scheme[Role.CloseOff]
    val CloseX: Color get() = scheme[Role.CloseX]
    val ArrowBg: Color get() = scheme[Role.ArrowBg]
    val ArrowEdge: Color get() = scheme[Role.ArrowEdge]
    val ArrowFg: Color get() = scheme[Role.ArrowFg]
    val Header: Color get() = scheme[Role.Header]
    val RowTop: Color get() = scheme[Role.RowTop]
    val RowBottom: Color get() = scheme[Role.RowBottom]
}

/** Fades [Pal] to [target] in 400 ms; a new target mid-fade starts from wherever the colours are. */
@Composable
fun MobstrawTheme(target: Scheme, content: @Composable () -> Unit) {
    LaunchedEffect(target) {
        val from = Pal.scheme
        if (from == target) return@LaunchedEffect
        animate(0f, 1f, animationSpec = tween(400, easing = FastOutSlowInEasing)) { t, _ -> Pal.scheme = from.lerp(target, t) }
        Pal.scheme = target
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Pal.Accent,
            onPrimary = Color.White,
            background = Pal.Bg,
            onBackground = Pal.Fg,
            surface = Pal.Panel,
            onSurface = Pal.Fg,
        ),
        content = content,
    )
}
