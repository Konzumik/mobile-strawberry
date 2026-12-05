package dev.konzumik.mobstraw.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.konzumik.mobstraw.R
import dev.konzumik.mobstraw.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Colours picked off the Strawberry desktop theme: near-black list, red sidebar, red pill for the playing row. */
object Pal {
    val Bg = Color(0xFF0F0B0C)
    val Panel = Color(0xFF161012)
    val Raise = Color(0xFF1F1719)
    val Fg = Color(0xFFE9E1E2)
    val Muted = Color(0xFFA3979A)
    val Dim = Color(0xFF6F6466)
    val Line = Color(0xFF2A2023)
    val Red = Color(0xFFC42633)
    val RedTop = Color(0xFFD0303C)
    val RedBottom = Color(0xFFA51A26)
    val OnRed = Color(0xFFFFD9DC)
    val SideA = Color(0xFF9A1C25)
    val SideB = Color(0xFF5A0D13)
    val ActiveBg = Color(0xFFE7D8DA)
    val ActiveFg = Color(0xFF2A1114)
    val Gold = Color(0xFFF4C542)
    val Online = Color(0xFF3CCF6A)
}

@Composable
fun MobstrawTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Pal.Red,
        onPrimary = Color.White,
        background = Pal.Bg,
        onBackground = Pal.Fg,
        surface = Pal.Panel,
        onSurface = Pal.Fg,
    ),
    content = content,
)

fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, s % 3600 / 60, s % 60)
    else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
}

fun Track.len() = if (durationMs > 0) fmt(durationMs) else "—"

fun plural(n: Int, one: String, few: String, many: String): String {
    val a = n % 10
    val b = n % 100
    return when {
        a == 1 && b != 11 -> one
        a in 2..4 && b !in 12..14 -> few
        else -> many
    }
}

fun tracksLabel(n: Int) = "$n ${plural(n, "дорожка", "дорожки", "дорожек")}"

fun Modifier.bottomLine(color: Color = Pal.Line) = drawBehind {
    val y = size.height - 0.5f
    drawLine(color, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
}

fun Modifier.topLine(color: Color = Pal.Line) = drawBehind {
    drawLine(color, Offset(0f, 0.5f), Offset(size.width, 0.5f), 1.dp.toPx())
}

/** One-line text with tabular digits; most of the app's text goes through here. */
@Composable
fun T(
    text: String,
    size: TextUnit,
    color: Color = Pal.Fg,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    mono: Boolean = false,
    maxLines: Int = 1,
    align: TextAlign? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
) = Text(
    text,
    modifier,
    color = color,
    fontSize = size,
    fontWeight = weight,
    fontFamily = if (mono) FontFamily.Monospace else null,
    letterSpacing = letterSpacing,
    textAlign = align,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
    style = TextStyle(fontFeatureSettings = "tnum"),
)

/** Embedded cover art through MediaStore thumbnails, cached in memory. */
object Covers {
    private val cache = LruCache<String, ImageBitmap>(96)
    private val missing = HashSet<String>()

    suspend fun load(context: Context, t: Track, px: Int): ImageBitmap? {
        val key = "${t.id}@$px"
        cache.get(key)?.let { return it }
        if (key in missing) return null
        val bmp = withContext(Dispatchers.IO) { bitmap(context, t.uri, px)?.asImageBitmap() }
        if (bmp != null) cache.put(key, bmp) else missing += key
        return bmp
    }

    /** Blocking, uncached: for the playback service and the widgets, which have no Compose around. */
    fun bitmap(context: Context, uri: Uri, px: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) context.contentResolver.loadThumbnail(uri, Size(px, px), null)
        else embedded(context, uri, px)
    }.getOrNull()

    /** Android 8–9: pull the picture out of the tags ourselves, downsampled to roughly [px]. */
    private fun embedded(context: Context, uri: Uri, px: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val bytes = retriever.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) sample *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } finally {
            retriever.release()
        }
    }
}

@Composable
fun Cover(t: Track?, modifier: Modifier, px: Int = 160, corner: Dp = 3.dp) {
    val context = LocalContext.current
    val bmp by produceState<ImageBitmap?>(null, t?.id, px) { value = t?.let { Covers.load(context, it, px) } }
    Box(modifier.clip(RoundedCornerShape(corner)).background(Pal.Raise), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Image(painterResource(R.drawable.albums), null, Modifier.fillMaxSize(0.7f))
    }
}

@Composable
fun TrackRow(
    t: Track,
    current: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    number: Int? = null,
    title: String = t.title,
    subtitle: String = listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" · "),
    startPadding: Dp = 8.dp,
) {
    val haptic = LocalHapticFeedback.current
    val pill = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (current) Modifier
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                    .shadow(8.dp, pill, ambientColor = Pal.Red, spotColor = Pal.Red)
                    .clip(pill)
                    .background(Brush.verticalGradient(listOf(Pal.RedTop, Pal.RedBottom)))
                else Modifier,
            )
            .combinedClickable(onClick = onClick, onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongClick()
            })
            .heightIn(min = 50.dp)
            .padding(
                start = if (current) startPadding - 4.dp else startPadding,
                end = if (current) 8.dp else 12.dp,
                top = 4.dp,
                bottom = 4.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
            when {
                current -> Text(if (playing) "▶" else "❚❚", color = Color.White, fontSize = 10.sp)
                number != null -> T("$number", 11.sp, Pal.Muted, mono = true)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            T(title, 14.sp, weight = FontWeight.Medium)
            if (subtitle.isNotEmpty()) T(subtitle, 12.sp, if (current) Pal.OnRed else Pal.Muted)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            T(t.len(), 13.sp, weight = FontWeight.Medium)
            T(t.tech, 10.sp, if (current) Pal.OnRed else Pal.Dim, mono = true)
        }
    }
}

@Composable
fun Empty(icon: Int, text: String) {
    Column(
        Modifier.fillMaxSize().padding(30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(icon), null, Modifier.size(64.dp).alpha(0.6f))
        Spacer(Modifier.size(12.dp))
        Text(text, color = Pal.Muted, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center)
    }
}

/** The search/filter box of the library and the playlists: hint, clear cross, the keyboard's search key hides the keyboard. */
@Composable
fun SearchField(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    focus: FocusRequester,
    modifier: Modifier = Modifier,
    height: Dp = 38.dp,
    /** Show the cross even when empty, for a field that the cross closes. */
    alwaysClear: Boolean = false,
    onClear: () -> Unit = { onChange("") },
) {
    val focusManager = LocalFocusManager.current
    BasicTextField(
        value,
        onChange,
        modifier
            .height(height)
            .focusRequester(focus)
            .clip(RoundedCornerShape(6.dp))
            .background(Pal.Panel)
            .border(1.dp, Color(0xFF3A2D30), RoundedCornerShape(6.dp))
            .padding(start = 12.dp),
        singleLine = true,
        textStyle = TextStyle(color = Pal.Fg, fontSize = 14.sp),
        cursorBrush = SolidColor(Pal.Red),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        decorationBox = { inner ->
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) T(hint, 14.sp, Pal.Dim)
                    inner()
                }
                if (value.isNotEmpty() || alwaysClear) {
                    Box(
                        Modifier.size(height).clickable(onClickLabel = "Очистить", onClick = onClear),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(painterResource(R.drawable.edit_clear_list), null, Modifier.size(18.dp))
                    }
                }
            }
        },
    )
}
