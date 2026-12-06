package dev.konzumik.mobstraw.coda

import androidx.annotation.StringRes
import dev.konzumik.mobstraw.R

/** coda's display modes, in the order its keys 1–4 had them. */
enum class CodaMode(@param:StringRes val title: Int) {
    Bars(R.string.coda_bars),
    Mirror(R.string.coda_mirror),
    Mountains(R.string.coda_mountains),
    Ring(R.string.coda_ring),
}

/** What the little analyzer in the player draws; tapping it goes to the next one. Ring doesn't fit in a strip. */
enum class MiniViz(@param:StringRes val title: Int, val mode: CodaMode?) {
    Strawberry(R.string.coda_strawberry, null),
    Bars(R.string.coda_bars, CodaMode.Bars),
    Mirror(R.string.coda_mirror, CodaMode.Mirror),
    Mountains(R.string.coda_mountains, CodaMode.Mountains),
}
