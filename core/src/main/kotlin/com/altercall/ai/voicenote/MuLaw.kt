package com.altercall.ai.voicenote

/**
 * G.711 µ-law: 16-bit samples in 8 bits, the way telephone audio has always been carried. Halves a voice note without a
 * codec, so a full minute at 16 kHz is under 1 MB and still fits one database row.
 */
object MuLaw {
    private const val BIAS = 0x84
    private const val CLIP = 32_635

    fun encode(pcm: ShortArray, length: Int = pcm.size): ByteArray = ByteArray(length) { encode(pcm[it]) }
    fun decode(mu: ByteArray): ShortArray = ShortArray(mu.size) { decode(mu[it]) }

    fun encode(sample: Short): Byte {
        val s = sample.toInt()
        val sign = if (s < 0) 0x80 else 0
        val magnitude = minOf(if (s < 0) -s else s, CLIP) + BIAS
        val exponent = (31 - Integer.numberOfLeadingZeros(magnitude)) - 7
        val mantissa = (magnitude shr (exponent + 3)) and 0x0F
        return (sign or (exponent shl 4) or mantissa).inv().toByte()
    }

    fun decode(mu: Byte): Short {
        val u = mu.toInt().inv() and 0xFF
        val exponent = (u shr 4) and 0x07
        val magnitude = (((u and 0x0F) shl 3) + BIAS shl exponent) - BIAS
        return (if (u and 0x80 != 0) -magnitude else magnitude).toShort()
    }
}

/**
 * Brings a quiet recording up to a comfortable level: a caller heard across the room from the loudspeaker is faint.
 * The loudest 0.1 % of samples (a click, the beep's echo) don't hold the voice down. Never makes anything quieter.
 */
fun ShortArray.levelled(target: Int = 22_000, maxGain: Float = 12f): ShortArray {
    if (isEmpty()) return this
    val histogram = IntArray(33)
    for (s in this) histogram[minOf(32, kotlin.math.abs(s.toInt()) / 1024)]++
    var above = 0
    var bucket = 32
    while (bucket > 0 && above + histogram[bucket] <= size / 1000) { above += histogram[bucket]; bucket-- }
    val peak = if (bucket == 0) maxOf(1, maxOf { minOf(1023, kotlin.math.abs(it.toInt())) }) else (bucket + 1) * 1024
    val gain = (target.toFloat() / peak).coerceIn(1f, maxGain)
    if (gain == 1f) return this
    return ShortArray(size) { (this[it] * gain).toInt().coerceIn(-32_768, 32_767).toShort() }
}
