package dev.konzumik.mobstraw.coda

import dev.konzumik.mobstraw.player.SpectrumTap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

// Port of coda's analyzer.rs: FFT → log bands → decibels → automatic gain → smoothing and peaks.
// Motion constants are coda's defaults.

class Analyzer(sampleRate: Int, bands: Int) {
    var sampleRate = sampleRate
        private set
    private var binHz = sampleRate.toFloat() / FFT_SIZE

    private val fft = Fft(FFT_SIZE)
    // periodic Hann window
    private val window = FloatArray(FFT_SIZE) { 0.5f - 0.5f * cos(2f * PI.toFloat() * it / FFT_SIZE) }
    private val re = FloatArray(FFT_SIZE)
    private val im = FloatArray(FFT_SIZE)
    private val power = FloatArray(FFT_SIZE / 2 + 1)

    // band edges in FFT bins (fractional) and log2(center / 1 kHz)
    private var lo = FloatArray(0)
    private var hi = FloatArray(0)
    private var octave = FloatArray(0)

    /** Normalised band values 0..1 before any smoothing. */
    private var raw = FloatArray(0)
    private var input = FloatArray(0)
    /** Height after the rise/fall stage, before the integrator. */
    private var shaped = FloatArray(0)
    private var fallFrom = FloatArray(0)
    private var fallT = FloatArray(0)
    private var hold = FloatArray(0)
    private var fall = FloatArray(0)

    /** Current bar heights, 0..1 */
    var levels = FloatArray(0)
        private set
    /** Peak heights, 0..1 */
    var peaks = FloatArray(0)
        private set
    var ceilingDb = CEIL_MIN_DB
        private set

    val bands: Int get() = levels.size
    val idle: Boolean get() = levels.all { it < 1e-3f } && peaks.all { it < 1e-3f }

    init {
        setBands(bands)
    }

    fun setSampleRate(rate: Int) {
        if (rate == sampleRate || rate <= 0) return
        sampleRate = rate
        binHz = rate.toFloat() / FFT_SIZE
        edges(levels.size)
    }

    /** Rebuilds the bands (on resize). Heights are resampled so the picture doesn't drop to zero. */
    fun setBands(count: Int) {
        val n = max(count, 1)
        edges(n)
        input = resample(input, n)
        shaped = resample(shaped, n)
        fallFrom = shaped.copyOf()
        levels = resample(levels, n)
        peaks = resample(peaks, n)
        raw = FloatArray(n)
        fallT = FloatArray(n)
        hold = FloatArray(n)
        fall = FloatArray(n)
    }

    private fun edges(n: Int) {
        val ratio = F_MAX / F_MIN
        fun edge(i: Int) = F_MIN * ratio.pow(i.toFloat() / n)
        lo = FloatArray(n) { edge(it) / binHz }
        hi = FloatArray(n) { edge(it + 1) / binHz }
        octave = FloatArray(n) { ln(sqrt(edge(it) * edge(it + 1)) / 1000f) / LN2 }
    }

    fun process(samples: FloatArray, live: Boolean, dt: Float) {
        for (i in 0 until FFT_SIZE) {
            re[i] = if (live) samples[i] * window[i] else 0f
            im[i] = 0f
        }
        fft.transform(re, im)

        // normalised so a full-scale sine ≈ 0 dB (the Hann window sums to N/2)
        val norm = 4f / FFT_SIZE
        for (k in power.indices) power[k] = (re[k] * re[k] + im[k] * im[k]) * norm * norm

        // raw holds dB for now
        val n = levels.size
        var frameMax = -Float.MAX_VALUE
        for (i in 0 until n) {
            raw[i] = 10f * log10(bandPower(lo[i], hi[i]) + 1e-14f) + TILT_DB_PER_OCT * octave[i]
            frameMax = max(frameMax, raw[i])
        }

        // automatic gain: up fast, down slow
        val target = max(frameMax, CEIL_MIN_DB)
        val tau = if (target > ceilingDb) AGC_UP else AGC_DOWN
        ceilingDb += (target - ceilingDb) * smooth(dt, tau)

        val floor = ceilingDb + HEADROOM_DB - RANGE_DB
        for (i in 0 until n) raw[i] = ((raw[i] - floor) / RANGE_DB).coerceIn(0f, 1f)

        val kIn = smooth(dt, SMOOTH_IN)
        val kRise = smooth(dt, RISE)
        val kInt = smooth(dt, INTEGRAL)
        for (i in 0 until n) {
            val left = raw[max(i - 1, 0)]
            val right = raw[min(i + 1, n - 1)]
            val v = raw[i] * (1f - 2f * SPREAD) + (left + right) * SPREAD
            input[i] += (v - input[i]) * kIn
            val inp = input[i]

            // up fast; down along a parabola from where the fall began (like cava)
            val cur = shaped[i]
            val s = if (inp >= cur) {
                val up = cur + (inp - cur) * kRise
                fallFrom[i] = up
                fallT[i] = 0f
                up
            } else {
                fallT[i] += dt
                val x = fallT[i] / FALL_TIME
                max(fallFrom[i] * (1f - x * x), inp)
            }
            shaped[i] = s
            levels[i] += (s - levels[i]) * kInt
            val lvl = levels[i]

            // peak: hangs, then falls with acceleration
            if (lvl >= peaks[i]) {
                peaks[i] = lvl
                hold[i] = PEAK_HOLD
                fall[i] = 0f
            } else if (hold[i] > 0f) {
                hold[i] -= dt
            } else {
                fall[i] += PEAK_GRAVITY * dt
                peaks[i] = max(peaks[i] - fall[i] * dt, lvl)
            }
        }
    }

    /** Energy in the band [lo, hi) in bins: bin k covers [k-0.5, k+0.5), take the overlapping share. Works for bands narrower than a bin. */
    private fun bandPower(lo: Float, hi: Float): Float {
        val k0 = floor(lo + 0.5f).toInt()
        val k1 = min(floor(hi + 0.5f).toInt(), power.size - 1)
        var sum = 0f
        for (k in k0..k1) {
            val overlap = min(hi, k + 0.5f) - max(lo, k - 0.5f)
            if (overlap > 0f) sum += power[k] * overlap
        }
        return sum
    }

    companion object {
        const val FFT_SIZE = 4096 // ~85 ms window, 11.7 Hz per bin at 48 kHz

        private const val F_MIN = 40f
        private const val F_MAX = 12_500f
        /** How many dB fit from the bottom of the screen to the top. */
        private const val RANGE_DB = 48f
        /** Room above the loudest band, so the bass doesn't hit the ceiling all the time. */
        private const val HEADROOM_DB = 2f
        /** The ceiling never goes below this: silence doesn't get amplified into noise. */
        private const val CEIL_MIN_DB = -42f
        private const val AGC_UP = 0.08f
        private const val AGC_DOWN = 4f

        // motion; times in seconds, accelerations in screens/s²
        /** Share of neighbouring bands in a band's value (smooths the outline). */
        private const val SPREAD = 0.15f
        private const val SMOOTH_IN = 0f
        private const val RISE = 0.02f
        /** Fall like cava: along a parabola, to zero from any height in this time. */
        private const val FALL_TIME = 0.6f
        /** Output integrator (cava's noise_reduction): rounds the motion. */
        private const val INTEGRAL = 0.025f
        private const val PEAK_HOLD = 0.4f
        private const val PEAK_GRAVITY = 1.6f
        /** Spectrum tilt, dB per octave around 1 kHz. */
        private const val TILT_DB_PER_OCT = -1f

        private val LN2 = ln(2f)

        /** FPS-independent exponential smoothing factor. */
        private fun smooth(dt: Float, tau: Float) = if (tau <= 0f) 1f else 1f - exp(-dt / tau)

        private fun resample(v: FloatArray, n: Int): FloatArray {
            if (v.isEmpty()) return FloatArray(n)
            return FloatArray(n) { i ->
                val x = ((i + 0.5f) / n * v.size - 0.5f).coerceIn(0f, (v.size - 1).toFloat())
                val j = floor(x).toInt()
                val t = x - j
                val k = min(j + 1, v.size - 1)
                v[j] * (1f - t) + v[k] * t
            }
        }
    }
}

/** In-place radix-2 FFT; coda uses rustfft, the result is the same. */
private class Fft(private val n: Int) {
    private val rev = IntArray(n)
    private val cos = FloatArray(n / 2)
    private val sin = FloatArray(n / 2)

    init {
        val bits = Integer.numberOfTrailingZeros(n)
        for (i in 0 until n) rev[i] = Integer.reverse(i) ushr (32 - bits)
        for (k in 0 until n / 2) {
            val a = -2.0 * PI * k / n
            cos[k] = kotlin.math.cos(a).toFloat()
            sin[k] = kotlin.math.sin(a).toFloat()
        }
    }

    fun transform(re: FloatArray, im: FloatArray) {
        for (i in 0 until n) {
            val j = rev[i]
            if (j > i) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var k = 0
                for (j in start until start + half) {
                    val l = j + half
                    val tr = cos[k] * re[l] - sin[k] * im[l]
                    val ti = cos[k] * im[l] + sin[k] * re[l]
                    re[l] = re[j] - tr
                    im[l] = im[j] - ti
                    re[j] += tr
                    im[j] += ti
                    k += step
                }
                start += size
            }
            size *= 2
        }
    }
}

/** The player's audio through an [Analyzer]; call [step] once per frame. */
class Spectrum(bands: Int) {
    val analyzer = Analyzer(SpectrumTap.sampleRate, bands)
    private val samples = FloatArray(Analyzer.FFT_SIZE)

    var live = false
        private set

    fun step(dt: Float) {
        live = SpectrumTap.read(samples)
        analyzer.setSampleRate(SpectrumTap.sampleRate)
        analyzer.process(samples, live, dt)
    }
}

/** Spectrum value at a fractional position u ∈ [0, 1]: Catmull-Rom between bands, so the outline is smooth, not stepped. */
fun sample(v: FloatArray, u: Float): Float {
    val n = v.size
    if (n == 0) return 0f
    val x = u.coerceIn(0f, 1f) * (n - 1)
    val i = floor(x).toInt()
    val t = x - i
    fun at(k: Int) = v[k.coerceIn(0, n - 1)]
    val p0 = at(i - 1)
    val p1 = at(i)
    val p2 = at(i + 1)
    val p3 = at(i + 2)
    val r = 0.5f * (2f * p1 + (-p0 + p2) * t + (2f * p0 - 5f * p1 + 4f * p2 - p3) * t * t + (-p0 + 3f * p1 - 3f * p2 + p3) * t * t * t)
    return r.coerceIn(0f, 1f)
}

/** Text colour from a palette stop, lifted to at least [minL]. */
fun textColor(c: Lab, minL: Float) = Lab(max(c.l, minL), c.a, c.b).intoGamut().toColor()

