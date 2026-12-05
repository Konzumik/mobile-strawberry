package dev.konzumik.mobstraw.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Decoded audio on its way to the speaker, for the visualizer.
 *
 * Every buffer is stored with its media timestamp, and the sink keeps reporting which timestamp is audible right now.
 * Together they let the spectrum match what you hear instead of running a whole AudioTrack buffer (250+ ms) ahead.
 * This is coda's Playhead, but with exact timestamps instead of an estimated lag.
 */
object SpectrumTap {
    private const val RING = 1 shl 17 // ~3 s at 44.1 kHz: covers the sink buffer plus an FFT window
    private const val MASK = (RING - 1).toLong()
    /** Past the end of the decoded audio by more than this, there is nothing to show. */
    private const val OVERRUN_US = 60_000L
    /** No position report for this long means playback stalled. */
    private const val STALE_US = 250_000L

    private class Anchor(val index: Long, val timeUs: Long, val sampleRate: Int)

    private val lock = Any()
    private val ring = FloatArray(RING)
    private var written = 0L
    private val anchors = ArrayDeque<Anchor>()
    private var positionUs = Long.MIN_VALUE
    private var positionAt = 0L
    private var playing = false

    @Volatile
    var sampleRate = 48_000
        private set

    internal fun write(buffer: ByteBuffer, timeUs: Long, encoding: Int, channels: Int, rate: Int) {
        val bytes = when (encoding) {
            C.ENCODING_PCM_8BIT -> 1
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val frames = b.remaining() / (bytes * channels)
        if (frames == 0) return
        synchronized(lock) {
            anchors.addLast(Anchor(written, timeUs, rate))
            if (anchors.size > 512) anchors.removeFirst()
            var at = b.position()
            repeat(frames) {
                var sum = 0f
                repeat(channels) {
                    sum += sample(b, at, encoding)
                    at += bytes
                }
                ring[(written and MASK).toInt()] = sum / channels
                written++
            }
        }
    }

    private fun sample(b: ByteBuffer, at: Int, encoding: Int): Float = when (encoding) {
        C.ENCODING_PCM_16BIT -> b.getShort(at) / 32768f
        C.ENCODING_PCM_FLOAT -> b.getFloat(at)
        C.ENCODING_PCM_24BIT -> ((b.get(at).toInt() and 0xFF) or ((b.get(at + 1).toInt() and 0xFF) shl 8) or (b.get(at + 2).toInt() shl 16)) / 8388608f
        C.ENCODING_PCM_32BIT -> b.getInt(at) / 2147483648f
        C.ENCODING_PCM_8BIT -> ((b.get(at).toInt() and 0xFF) - 128) / 128f
        else -> 0f
    }

    internal fun position(us: Long) = synchronized(lock) {
        positionUs = us
        positionAt = System.nanoTime()
    }

    internal fun playing(on: Boolean) = synchronized(lock) {
        playing = on
        positionAt = System.nanoTime()
    }

    internal fun flush() = synchronized(lock) {
        anchors.clear()
        positionUs = Long.MIN_VALUE
    }

    /** Fills [out] with the audio that ends at what is audible right now. False when nothing is playing. */
    fun read(out: FloatArray): Boolean = synchronized(lock) {
        if (!playing || positionUs == Long.MIN_VALUE || anchors.isEmpty()) return false
        val age = (System.nanoTime() - positionAt) / 1000
        if (age > STALE_US) return false
        val now = positionUs + age
        val a = anchors.lastOrNull { it.timeUs <= now } ?: return false
        val newest = anchors.last()
        val decodedUntil = newest.timeUs + (written - newest.index) * 1_000_000 / newest.sampleRate
        if (now > decodedUntil + OVERRUN_US) return false
        sampleRate = a.sampleRate
        val end = min(a.index + (now - a.timeUs) * a.sampleRate / 1_000_000, written)
        val start = end - out.size
        if (start < 0 || written - start > RING) return false
        for (i in out.indices) out[i] = ring[((start + i) and MASK).toInt()]
        true
    }
}

/** Passes everything to the real sink and shows [SpectrumTap] the audio and the playback position on the way. */
@OptIn(UnstableApi::class)
class TappedAudioSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    private var encoding = C.ENCODING_INVALID
    private var channels = 0
    private var rate = 0
    private var lastBuffer: ByteBuffer? = null
    private var lastTimeUs = Long.MIN_VALUE

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        encoding = if (inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW) inputFormat.pcmEncoding else C.ENCODING_INVALID
        channels = inputFormat.channelCount
        rate = inputFormat.sampleRate
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // A buffer the sink couldn't take yet comes back again; record it only the first time.
        if (buffer !== lastBuffer || presentationTimeUs != lastTimeUs) {
            lastBuffer = buffer
            lastTimeUs = presentationTimeUs
            if (encoding != C.ENCODING_INVALID && channels > 0 && rate > 0) SpectrumTap.write(buffer, presentationTimeUs, encoding, channels, rate)
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long =
        super.getCurrentPositionUs(sourceEnded).also { if (it != AudioSink.CURRENT_POSITION_NOT_SET) SpectrumTap.position(it) }

    override fun play() {
        super.play()
        SpectrumTap.playing(true)
    }

    override fun pause() {
        super.pause()
        SpectrumTap.playing(false)
    }

    override fun flush() {
        super.flush()
        lastBuffer = null
        SpectrumTap.flush()
    }

    override fun reset() {
        super.reset()
        lastBuffer = null
        SpectrumTap.flush()
        SpectrumTap.playing(false)
    }
}
