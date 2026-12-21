package com.lostf1sh.pixelplayeross.data.equalizer

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow

/**
 * Bauer stereophonic-to-binaural crossfeed for headphones, adapted from libbs2b
 * (Copyright (c) 2005 Boris Mikhaylov, MIT License, http://bs2b.sourceforge.net).
 *
 * Each ear gets the other channel through a one-pole low-pass (the head shadow) at
 * the level's cut frequency, and its own channel through a matching high boost, so a mono signal
 * stays at unity at low frequencies while hard-panned bass reaches both ears.
 *
 * Not thread-safe; owned by the playback thread through [EqualizerDsp].
 */
internal class Crossfeed {

    private var a0Lo = 0.0
    private var b1Lo = 0.0
    private var a0Hi = 0.0
    private var a1Hi = 0.0
    private var b1Hi = 0.0
    private var gain = 1.0

    private var loL = 0.0
    private var loR = 0.0
    private var hiL = 0.0
    private var hiR = 0.0
    private var inL = 0.0
    private var inR = 0.0

    /** [cutoffHz] and [feedDb] as in [CrossfeedLevel]; may change while playing. */
    fun configure(sampleRate: Int, cutoffHz: Double, feedDb: Double) {
        val gbLo = feedDb * -5.0 / 6.0 - 3.0
        val gbHi = feedDb / 6.0 - 3.0
        val gLo = 10.0.pow(gbLo / 20.0)
        val gHi = 1.0 - 10.0.pow(gbHi / 20.0)
        val fcHi = cutoffHz * 2.0.pow((gbLo - 20.0 * log10(gHi)) / 12.0)

        var x = exp(-2.0 * PI * cutoffHz / sampleRate)
        b1Lo = x
        a0Lo = gLo * (1.0 - x)

        x = exp(-2.0 * PI * fcHi / sampleRate)
        b1Hi = x
        a0Hi = 1.0 - gHi * (1.0 - x)
        a1Hi = -x

        gain = 1.0 / (1.0 - gHi + gLo)
    }

    fun reset() {
        loL = 0.0; loR = 0.0; hiL = 0.0; hiR = 0.0; inL = 0.0; inR = 0.0
    }

    /** Crossfeeds the stereo frame at [i], blended with the dry frame by [mix] (0..1). */
    fun process(samples: DoubleArray, i: Int, mix: Double) {
        val l = samples[i]
        val r = samples[i + 1]
        loL = a0Lo * l + b1Lo * loL
        loR = a0Lo * r + b1Lo * loR
        hiL = a0Hi * l + a1Hi * inL + b1Hi * hiL
        hiR = a0Hi * r + a1Hi * inR + b1Hi * hiR
        inL = l
        inR = r
        val outL = (hiL + loR) * gain
        val outR = (hiR + loL) * gain
        samples[i] = l + (outL - l) * mix
        samples[i + 1] = r + (outR - r) * mix
    }
}
