package com.snapshort.editor.audio

import kotlin.math.sqrt

/** Finds beat-like onsets in music with a simple energy-flux peak picker. */
object BeatDetector {

    /** Returns onset times in milliseconds, at least [minGapMs] apart. */
    fun detect(audio: PcmAudio, minGapMs: Long = 280): List<Long> {
        val hop = audio.sampleRate / 50 // 20 ms frames
        if (hop <= 0 || audio.samples.size < hop * 4) return emptyList()
        val frames = audio.samples.size / hop
        val energy = DoubleArray(frames)
        for (f in 0 until frames) {
            var sum = 0.0
            val base = f * hop
            for (i in 0 until hop) {
                val s = audio.samples[base + i].toDouble()
                sum += s * s
            }
            energy[f] = sqrt(sum / hop)
        }
        // Spectral-flux style onset strength: positive change in energy.
        val flux = DoubleArray(frames)
        for (f in 1 until frames) flux[f] = (energy[f] - energy[f - 1]).coerceAtLeast(0.0)

        val window = 25 // 0.5 s local average
        val minGapFrames = (minGapMs / 20).toInt()
        val beats = mutableListOf<Long>()
        var last = -minGapFrames
        for (f in 1 until frames - 1) {
            val from = (f - window).coerceAtLeast(0)
            val to = (f + window).coerceAtMost(frames - 1)
            var mean = 0.0
            for (k in from..to) mean += flux[k]
            mean /= (to - from + 1)
            val isPeak = flux[f] > flux[f - 1] && flux[f] >= flux[f + 1]
            if (isPeak && flux[f] > mean * 1.6 && flux[f] > 50 && f - last >= minGapFrames) {
                beats += f * 20L
                last = f
            }
        }
        return beats
    }
}
