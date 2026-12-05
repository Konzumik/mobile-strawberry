package dev.konzumik.mobstraw.coda

import androidx.compose.ui.graphics.Color
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// Port of coda's color.rs: colours and gradients in OKLab (https://bottosson.github.io/posts/oklab/).
// Mixing in OKLab has no muddy grey-brown middles like RGB.

data class Lab(val l: Float, val a: Float, val b: Float) {
    /** Saturation in OKLCh: 0 is grey, ~0.1 juicy, ~0.3 the edge of sRGB. */
    val chroma: Float get() = hypot(a, b)

    /** Hue in radians. */
    val hue: Float get() = atan2(b, a)

    /** ΔE in OKLab: ~0.02 barely visible, ~0.1 clearly different. */
    fun dist(o: Lab) = sqrt((l - o.l).pow(2) + (a - o.a).pow(2) + (b - o.b).pow(2))

    fun scale(f: Float) = Lab(l * f, a * f, b * f)

    fun inGamut() = linear().all { it in -1e-4f..1f + 1e-4f }

    /** Lowers saturation until the colour fits sRGB; lightness and hue stay (clipping channels would shift the hue). */
    fun intoGamut(): Lab {
        if (inGamut()) return this
        val h = hue
        var lo = 0f
        var hi = chroma
        repeat(20) {
            val mid = (lo + hi) * 0.5f
            if (lch(l, mid, h).inGamut()) lo = mid else hi = mid
        }
        return lch(l, lo, h)
    }

    /**
     * Mix that keeps saturation: the hue comes from the plain mix, the chroma is interpolated separately.
     * Otherwise between opposite hues (blue → orange) the middle goes grey.
     */
    fun mix(o: Lab, t: Float): Lab {
        val m = Lab(l + (o.l - l) * t, a + (o.a - a) * t, b + (o.b - b) * t)
        if (m.chroma < 1e-4f) return m // exactly opposite colours: no hue left, keep as is
        return lch(m.l, chroma + (o.chroma - chroma) * t, m.hue).intoGamut()
    }

    fun toColor(): Color {
        val (r, g, bl) = linear()
        return Color(fromLinear(r), fromLinear(g), fromLinear(bl))
    }

    private fun linear(): FloatArray {
        val l1 = l + 0.3963377774f * a + 0.2158037573f * b
        val m1 = l - 0.1055613458f * a - 0.0638541728f * b
        val s1 = l - 0.0894841775f * a - 1.2914855480f * b
        val (l3, m3, s3) = Triple(l1 * l1 * l1, m1 * m1 * m1, s1 * s1 * s1)
        return floatArrayOf(
            4.0767416621f * l3 - 3.3077115913f * m3 + 0.2309699292f * s3,
            -1.2684380046f * l3 + 2.6097574011f * m3 - 0.3413193965f * s3,
            -0.0041960863f * l3 - 0.7034186147f * m3 + 1.7076147010f * s3,
        )
    }

    companion object {
        val WHITE = Lab(1f, 0f, 0f)

        fun lch(l: Float, chroma: Float, hue: Float) = Lab(l, chroma * cos(hue), chroma * sin(hue))

        fun rgb(r: Int, g: Int, b: Int): Lab {
            val lr = toLinear(r)
            val lg = toLinear(g)
            val lb = toLinear(b)
            val l = cbrt(0.4122214708f * lr + 0.5363325363f * lg + 0.0514459929f * lb)
            val m = cbrt(0.2119034982f * lr + 0.6806995451f * lg + 0.1073969566f * lb)
            val s = cbrt(0.0883024619f * lr + 0.2817188376f * lg + 0.6299787005f * lb)
            return Lab(
                0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
                1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
                0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s,
            )
        }

        fun hex(v: Int) = rgb(v shr 16 and 0xFF, v shr 8 and 0xFF, v and 0xFF)

        private fun toLinear(c: Int): Float {
            val x = c / 255f
            return if (x <= 0.04045f) x / 12.92f else ((x + 0.055f) / 1.055f).pow(2.4f)
        }

        private fun fromLinear(c: Float): Float {
            val x = c.coerceIn(0f, 1f)
            return if (x <= 0.0031308f) 12.92f * x else 1.055f * x.pow(1f / 2.4f) - 0.055f
        }
    }
}

/** Even gradient over several stops; t from 0 to 1. */
class Gradient(private val stops: List<Lab>) {
    fun lab(t: Float): Lab {
        val last = stops.size - 1
        if (last == 0) return stops[0]
        val x = t.coerceIn(0f, 1f) * last
        val i = min(floor(x).toInt(), last - 1)
        return stops[i].mix(stops[i + 1], x - i)
    }
}
