package io.github.linuxkernel44.mixledger.data.player

import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Synthetic music for the demo mode: a small drum machine, bass, pad and lead that make something that looks and sounds
 * like a song (sections of different loudness, so the waveform has a shape). Nothing here is copyrighted: it is all
 * generated from sine waves and a seeded noise source. Different [Spec]s give different "mixes" so A/B is audible.
 */
object SampleAudio {
    const val SAMPLE_RATE = 22_050

    /** Bump when the generator changes, so cached files from an older version are not reused. */
    const val REVISION = 3

    private val SIN = FloatArray(4096) { sin(2 * PI * it / 4096).toFloat() }

    /** Sine of [cycles] (1.0 = one full turn), from a table: this runs millions of times per song. */
    private fun fsin(cycles: Double): Double = SIN[((cycles - Math.floor(cycles)) * 4096).toInt() and 4095].toDouble()

    fun sampleCount(spec: Spec) = (spec.seconds * SAMPLE_RATE).toInt().coerceAtLeast(SAMPLE_RATE)

    data class Spec(
        val seconds: Double,
        val bpm: Double = 100.0,
        /** Root note as MIDI number (A1 = 33). */
        val root: Int = 33,
        /** 0..1 amount of low end. */
        val bass: Double = 0.6,
        /** 0..1 amount of high end (hats, lead). */
        val air: Double = 0.5,
        /** Overall level 0..1. */
        val level: Double = 0.7,
        val seed: Int = 1,
    )

    private fun hz(midi: Double) = 440.0 * 2.0.pow((midi - 69.0) / 12.0)

    /** Section loudness over time, repeating every 8 bars, with an intro ramp and an outro fade. */
    private fun sectionGain(bar: Int, totalBars: Int): Double {
        val pattern = doubleArrayOf(0.5, 0.5, 0.7, 0.7, 0.7, 0.7, 1.0, 1.0, 1.0, 1.0, 0.6, 0.6)
        val g = pattern[(bar / 2) % pattern.size]
        val fadeIn = min(1.0, (bar + 1) / 2.0)
        val fadeOut = min(1.0, (totalBars - bar) / 2.0)
        return g * fadeIn * fadeOut
    }

    fun render(spec: Spec): ShortArray {
        val n = sampleCount(spec)
        val out = DoubleArray(n)
        val sr = SAMPLE_RATE.toDouble()
        val beatLen = (sr * 60.0 / spec.bpm).toInt()
        val barLen = beatLen * 4
        val eighthLen = beatLen / 2
        val sixteenthLen = beatLen / 4
        val totalBars = n / barLen + 1
        var noise = spec.seed * 2_654_435_761L.toInt()
        fun rnd(): Double { noise = noise * 1_664_525 + 1_013_904_223; return ((noise ushr 8) and 0xFFFF) / 32768.0 - 1.0 }

        // Minor progression i - VI - III - VII, in semitones from the root.
        val chords = arrayOf(intArrayOf(0, 3, 7), intArrayOf(-4, 0, 3), intArrayOf(3, 7, 10), intArrayOf(-2, 2, 5))
        val roots = intArrayOf(0, -4, 3, -2)
        val chordHz = Array(4) { c -> DoubleArray(3) { v -> hz(spec.root + 24.0 + chords[c][v]) / sr } }
        val bassHz = DoubleArray(4) { hz(spec.root + roots[it].toDouble()) / sr }
        val leadHz = Array(4) { c -> DoubleArray(3) { v -> hz(spec.root + 36.0 + chords[c][v]) / sr } }

        // Envelopes decay by a constant factor per sample instead of calling exp() for every sample.
        val kickDecay = exp(-12.0 / sr); val kickSweep = exp(-30.0 / sr)
        val snareDecay = exp(-18.0 / sr); val hatDecay = exp(-60.0 / sr)
        val bassDecay = exp(-5.0 / sr); val leadDecay = exp(-14.0 / sr)
        var kickEnv = 0.0; var kickSweepEnv = 0.0
        var snareEnv = 0.0; var hatEnv = 0.0; var bassEnv = 0.0; var leadEnv = 0.0
        var bassPhase = 0.0
        val padPhase = DoubleArray(3)
        var leadPhase = 0.0
        var hatLp = 0.0
        val bassAmt = 0.55 * spec.bass
        val hatAmt = 0.22 * (0.3 + 0.9 * spec.air)
        val kickAmt = 0.9 * (0.55 + 0.45 * spec.bass)
        val leadAmt = 0.2 * (0.4 + spec.air)

        for (i in 0 until n) {
            val barNo = i / barLen
            val inBar = i - barNo * barLen
            val beatNo = inBar / beatLen
            val inBeat = inBar - beatNo * beatLen
            val chord = barNo and 3
            val gain = sectionGain(barNo, totalBars)
            val k = inBeat / sr
            var s = 0.0

            if (inBeat == 0) { kickEnv = 1.0; kickSweepEnv = 1.0; if (beatNo == 1 || beatNo == 3) snareEnv = 1.0; bassEnv = 1.0 }
            // Kick on every beat: a falling sine.
            if (kickEnv > 0.001) {
                s += fsin(48 * k + 3 * (1 - kickSweepEnv)) * kickEnv * kickAmt
                kickEnv *= kickDecay; kickSweepEnv *= kickSweep
            }
            // Snare on 2 and 4: a noise burst plus a short tone.
            if (snareEnv > 0.001) {
                s += (rnd() * 0.5 + fsin(190 * k) * 0.35) * snareEnv * 0.7
                snareEnv *= snareDecay
            }
            // Hi-hat on every eighth note: high-passed noise, quieter off the beat.
            if (inBar % eighthLen == 0) hatEnv = if ((inBar / eighthLen) % 2 == 0) 1.0 else 0.6
            if (hatEnv > 0.001) {
                val raw = rnd()
                hatLp += 0.35 * (raw - hatLp)
                s += (raw - hatLp) * hatEnv * hatAmt
                hatEnv *= hatDecay
            }
            // Bass: a sine with a little saw on the chord root.
            bassPhase += bassHz[chord]
            val saw = 2 * (bassPhase - Math.floor(bassPhase + 0.5))
            s += (fsin(bassPhase) * 0.7 + saw * 0.18) * (0.75 + 0.25 * bassEnv) * bassAmt
            bassEnv *= bassDecay
            // Pad: three slow sines per chord with a gentle swell.
            var pad = 0.0
            for (v in 0 until 3) {
                padPhase[v] += chordHz[chord][v]
                pad += fsin(padPhase[v]) + 0.25 * fsin(2 * padPhase[v])
            }
            s += pad / 3 * 0.17 * (0.65 + 0.35 * abs(fsin(inBar.toDouble() / barLen / 2)))
            // Lead: arpeggio of the chord in sixteenth notes, only in the louder sections.
            if (gain > 0.65) {
                if (inBar % sixteenthLen == 0) leadEnv = 1.0
                val step = inBar / sixteenthLen
                leadPhase += leadHz[chord][step % 3] * (if (step % 8 >= 4) 2.0 else 1.0)
                s += fsin(leadPhase) * leadEnv * leadAmt
                leadEnv *= leadDecay
            }
            out[i] = s * gain
        }

        // Soft limiter and normalise to the requested level.
        var peak = 0.0
        for (v in out) peak = max(peak, abs(v))
        val scale = if (peak > 0) spec.level / peak else 1.0
        return ShortArray(n) { i ->
            val x = out[i] * scale
            val limited = x / (1 + abs(x) * 0.15)
            (limited.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
        }
    }

    /** Max absolute amplitude per bucket, 0..1 — the same measure the server's waveform uses. */
    fun peaks(samples: ShortArray, buckets: Int = 1000): FloatArray {
        if (samples.isEmpty()) return FloatArray(0)
        val out = FloatArray(min(buckets, samples.size))
        for (b in out.indices) {
            val lo = (samples.size.toLong() * b / out.size).toInt()
            val hi = max((samples.size.toLong() * (b + 1) / out.size).toInt(), lo + 1)
            var m = 0
            for (i in lo until min(hi, samples.size)) m = max(m, abs(samples[i].toInt()))
            out[b] = m / 32768f
        }
        return out
    }

    /** Mono 16-bit PCM WAV bytes header for [samples] samples. */
    fun wavHeader(samples: Int): ByteArray {
        val dataLen = samples * 2
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + dataLen); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(SAMPLE_RATE); putInt(SAMPLE_RATE * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(dataLen)
        }.array()
    }

    fun writeWav(samples: ShortArray, out: OutputStream) {
        out.write(wavHeader(samples.size))
        val buf = ByteBuffer.allocate(8192 * 2).order(ByteOrder.LITTLE_ENDIAN)
        var i = 0
        while (i < samples.size) {
            buf.clear()
            val end = min(samples.size, i + 8192)
            while (i < end) buf.putShort(samples[i++])
            out.write(buf.array(), 0, buf.position())
        }
    }

    /**
     * Makes sure [file] holds [spec]'s audio and returns its peaks. The first time it renders the song (a second or two);
     * afterwards the audio and its peaks come straight from disk. Safe to call from a background thread.
     */
    fun ensureFile(file: File, spec: Spec): FloatArray {
        val peaksFile = File(file.parentFile, file.name + ".peaks")
        val expected = 44L + sampleCount(spec) * 2L
        if (file.exists() && file.length() == expected && peaksFile.exists()) {
            runCatching {
                val bytes = peaksFile.readBytes()
                val fb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                return FloatArray(fb.remaining()).also { fb.get(it) }
            }
        }
        val samples = render(spec)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".part")
        tmp.outputStream().buffered().use { writeWav(samples, it) }
        tmp.renameTo(file)
        val peaks = peaks(samples)
        val buf = ByteBuffer.allocate(peaks.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        peaks.forEach { buf.putFloat(it) }
        peaksFile.writeBytes(buf.array())
        return peaks
    }
}
