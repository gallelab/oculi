package org.gallelab.oculi.ml

/**
 * Pure-Kotlin IEEE-754 binary16 (FP16) <-> binary32 (FP32) converter so binary model loaders
 * work identically on Android and JVM unit tests.
 */
object HalfFloat {
    fun toFloat(bits: Short): Float {
        val h = bits.toInt() and 0xFFFF
        val sign = (h ushr 15) and 0x0001
        val exp = (h ushr 10) and 0x001F
        val mant = h and 0x03FF

        val outBits = when (exp) {
            0 -> {
                if (mant == 0) {
                    sign shl 31
                } else {
                    // Subnormal FP16 -> normalized FP32
                    var m = mant
                    var e = 127 - 14
                    while ((m and 0x0400) == 0) {
                        m = m shl 1
                        e--
                    }
                    m = m and 0x03FF
                    (sign shl 31) or (e shl 23) or (m shl 13)
                }
            }
            31 -> {
                // Inf or NaN
                (sign shl 31) or (0xFF shl 23) or (mant shl 13)
            }
            else -> {
                val e = exp - 15 + 127
                (sign shl 31) or (e shl 23) or (mant shl 13)
            }
        }
        return Float.fromBits(outBits)
    }

    fun fromFloat(value: Float): Short {
        val bits = value.toRawBits()
        val sign = (bits ushr 16) and 0x8000
        val exp = ((bits ushr 23) and 0xFF) - 127 + 15
        val mant = bits and 0x007FFFFF

        return when {
            exp <= 0 -> {
                if (exp < -10) {
                    sign.toShort()
                } else {
                    val shifted = (mant or 0x00800000) ushr (1 - exp + 13)
                    (sign or shifted).toShort()
                }
            }
            exp >= 31 -> (sign or 0x7C00).toShort()
            else -> (sign or (exp shl 10) or (mant ushr 13)).toShort()
        }
    }
}
