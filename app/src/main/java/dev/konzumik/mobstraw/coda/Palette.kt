package dev.konzumik.mobstraw.coda

import android.graphics.Bitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

// Port of coda's palette.rs: palette from the cover, k-means in OKLab, dark and grey clusters dropped,
// saturation lifted, smooth blend between palettes. Constants and the seeded k-means are the same,
// so a cover gets the same palette as in the terminal.

object Palette {
    /** A palette is kept as 5 gradient stops, so any two palettes (of 3, 4 or 5 colours) blend point by point. */
    const val STOPS = 5

    private const val THUMB = 64
    private const val K = 8
    private const val ITERATIONS = 16
    /** Darker is mud, lighter is almost white. */
    private const val MIN_L = 0.30f
    private const val MAX_L = 0.97f
    /** Greyer than this, the cluster is skipped. */
    private const val MIN_CHROMA = 0.045f
    /** Palette colours must clearly differ. */
    private const val MIN_DIST = 0.08f
    private const val MAX_COLORS = 5
    /** Final colours have to glow on a dark background. */
    private const val OUT_L_MIN = 0.58f
    private const val OUT_L_MAX = 0.88f
    private const val OUT_MIN_CHROMA = 0.12f

    /** Default palette (no cover), bottom to top. */
    private val FALLBACK = intArrayOf(0x02D7F2, 0xB967FF, 0xFF2A6D, 0xFCEE0A)
    /** Accent for black-and-white covers. */
    private const val MONO_ACCENT = 0xFF2A55

    fun fallback(): List<Lab> = FALLBACK.map(Lab::hex)

    /**
     * A palette for a track without a cover, made from [seed] (its album or title): random-looking,
     * but the same every time, so a whole album keeps one set of colours.
     */
    fun random(seed: Long): List<Lab> {
        var state = seed xor 0x2545F4914F6CDD1DL
        if (state == 0L) state = 1L
        fun rand(): Float {
            state = state xor (state shl 13)
            state = state xor (state ushr 7)
            state = state xor (state shl 17)
            return (state ushr 40).toFloat() / (1L shl 24).toFloat()
        }
        val hue = rand() * 2f * PI.toFloat()
        // how far apart the hues are: from close neighbours to a near-triad
        val spread = Math.toRadians(listOf(32.0, 48.0, 72.0, 110.0)[(rand() * 4).toInt().coerceAtMost(3)]).toFloat()
        val colors = listOf(
            Lab.lch(0.62f, 0.17f, hue),
            Lab.lch(0.72f, 0.16f, hue + spread),
            Lab.lch(0.84f, 0.13f, hue + 2 * spread),
        ).map(::beautify)
        return smoothestOrder(colors)
    }

    private class Cluster(val center: Lab, val weight: Float)

    /** 3–5 colours in gradient order: bottom of the bars → top. */
    fun extract(cover: Bitmap): List<Lab> {
        val soft = if (cover.config == Bitmap.Config.HARDWARE) cover.copy(Bitmap.Config.ARGB_8888, false) else cover
        val thumb = Bitmap.createScaledBitmap(soft, THUMB, THUMB, true)
        val argb = IntArray(THUMB * THUMB)
        thumb.getPixels(argb, 0, THUMB, 0, 0, THUMB, THUMB)
        val px = argb.map { Lab.rgb(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) }
        val clusters = kmeans(px)

        // big and juicy beats small and faded
        val candidates = clusters
            .filter { it.center.l in MIN_L..MAX_L && it.center.chroma >= MIN_CHROMA }
            .sortedByDescending { it.weight.pow(0.6f) * it.center.chroma }

        // difference is checked after brightening, otherwise close dark colours merge once lifted
        val colors = ArrayList<Lab>()
        for (c in candidates) {
            if (colors.size == MAX_COLORS) break
            val b = beautify(c.center)
            if (colors.all { it.dist(b) >= MIN_DIST }) colors += b
        }

        when (colors.size) {
            0 -> return monochrome(clusters)
            1 -> return smoothestOrder(companions(colors[0]))
            2 -> {
                // the third one is a light highlight of the lighter colour
                val top = if (colors[0].l > colors[1].l) colors[0] else colors[1]
                colors += Lab.lch(min(top.l + 0.08f, 0.92f), top.chroma * 0.85f, top.hue).intoGamut()
            }
        }
        return smoothestOrder(colors)
    }

    /**
     * Order of colours in the gradient: try every permutation (120 at most) and take the one with the shortest
     * total step between neighbours. Sorting by lightness would put different hues side by side and stripe the bars.
     * The light end goes on top.
     */
    private fun smoothestOrder(colors: List<Lab>): List<Lab> {
        val n = colors.size
        fun pathLen(order: IntArray) = (0 until n - 1).sumOf { colors[order[it]].dist(colors[order[it + 1]]).toDouble() }.toFloat()
        var best = IntArray(n) { it }
        var bestLen = pathLen(best)
        val order = IntArray(n) { it }
        fun permute(k: Int) {
            if (k == n) {
                val len = pathLen(order)
                if (len < bestLen - 1e-6f) {
                    bestLen = len
                    best = order.copyOf()
                }
                return
            }
            for (i in k until n) {
                order[k] = order[i].also { order[i] = order[k] }
                permute(k + 1)
                order[k] = order[i].also { order[i] = order[k] }
            }
        }
        permute(0)
        if (colors[best[0]].l > colors[best[n - 1]].l) best.reverse()
        return best.map { colors[it] }
    }

    /** Into the working lightness range, with saturation pulled up. */
    private fun beautify(c: Lab): Lab {
        val l = c.l.coerceIn(minLightness(c.hue), OUT_L_MAX)
        return Lab.lch(l, max(c.chroma, OUT_MIN_CHROMA), c.hue).intoGamut()
    }

    /**
     * Minimum lightness depends on the hue: dark orange is brown, dark yellow is olive.
     * They need more light than red or blue to stay clean.
     */
    private fun minLightness(hue: Float): Float {
        val h = Math.toDegrees(hue.toDouble()).toFloat().mod(360f)
        // a smooth hill of the given height around the hue center (degrees)
        fun hill(center: Float, width: Float, height: Float): Float {
            val d = abs(h - center).let { min(it, 360f - it) }
            return if (d < width) height * 0.5f * (1f + cos(PI.toFloat() * d / width)) else 0f
        }
        return OUT_L_MIN + hill(60f, 40f, 0.13f) + hill(100f, 35f, 0.23f)
    }

    /** From one colour, a trio of neighbours by hue and lightness. */
    private fun companions(c: Lab): List<Lab> {
        val shift = Math.toRadians(20.0).toFloat()
        return listOf(
            Lab.lch(max(c.l - 0.14f, 0.5f), c.chroma * 1.1f, c.hue - shift).intoGamut(),
            c,
            Lab.lch(min(c.l + 0.12f, 0.92f), c.chroma * 0.75f, c.hue + shift).intoGamut(),
        )
    }

    /** Black-and-white cover: greys and one neon accent. With any hint of colour in the cover, the accent takes its hue. */
    private fun monochrome(clusters: List<Cluster>): List<Lab> {
        val hint = clusters.filter { it.weight >= 0.01f && it.center.chroma >= 0.02f }.maxByOrNull { it.center.chroma }
        val accent = hint?.let { Lab.lch(0.64f, 0.17f, it.center.hue).intoGamut() } ?: Lab.hex(MONO_ACCENT)
        return listOf(Lab(0.5f, 0f, 0f), accent, Lab(0.92f, 0f, 0f)).sortedBy { it.l }
    }

    private fun kmeans(px: List<Lab>): List<Cluster> {
        // seeded xorshift: one cover always gives one palette
        var state = 0x2545F4914F6CDD1DL
        fun rand(): Float {
            state = state xor (state shl 13)
            state = state xor (state ushr 7)
            state = state xor (state shl 17)
            return (state ushr 40).toFloat() / (1L shl 24).toFloat()
        }
        fun d2(p: Lab, c: Lab) = (p.l - c.l).pow(2) + (p.a - c.a).pow(2) + (p.b - c.b).pow(2)

        // k-means++: every next center away from the chosen ones
        val centers = arrayListOf(px[(rand() * px.size).toInt() % px.size])
        while (centers.size < K) {
            val dist = FloatArray(px.size) { i -> centers.minOf { d2(px[i], it) } }
            val total = dist.sum()
            if (total <= 0f) break // a single-colour picture
            var r = rand() * total
            var idx = px.size - 1
            for (i in dist.indices) {
                r -= dist[i]
                if (r <= 0f) {
                    idx = i
                    break
                }
            }
            centers += px[idx]
        }

        val counts = IntArray(centers.size)
        repeat(ITERATIONS) {
            val sums = Array(centers.size) { FloatArray(3) }
            counts.fill(0)
            for (p in px) {
                var best = 0
                var bestD = Float.MAX_VALUE
                for (i in centers.indices) {
                    val d = d2(p, centers[i])
                    if (d < bestD) {
                        bestD = d
                        best = i
                    }
                }
                sums[best][0] += p.l
                sums[best][1] += p.a
                sums[best][2] += p.b
                counts[best]++
            }
            for (i in centers.indices) {
                val n = counts[i]
                if (n > 0) centers[i] = Lab(sums[i][0] / n, sums[i][1] / n, sums[i][2] / n)
            }
        }
        return centers.mapIndexed { i, c -> Cluster(c, counts[i].toFloat() / px.size) }
    }

    private fun stops(colors: List<Lab>): List<Lab> {
        val g = Gradient(colors)
        return List(STOPS) { g.lab(it / (STOPS - 1).toFloat()) }
    }

    /** Smooth OKLab transition between palettes, 1.5 s. */
    class Blend(colors: List<Lab>) {
        private var from = stops(colors)
        private var to = from
        private var t = 1f

        val animating: Boolean get() = t < 1f

        /** New target. If the previous transition hasn't finished, start from what is on screen now, without a jump. */
        fun setTarget(colors: List<Lab>) {
            from = current()
            to = stops(colors)
            t = 0f
        }

        fun update(dt: Float) {
            t = min(t + dt / 1.5f, 1f)
        }

        fun current(): List<Lab> {
            val e = t * t * (3f - 2f * t) // smoothstep
            return List(STOPS) { from[it].mix(to[it], e) }
        }

        fun gradient() = Gradient(current())
    }
}
