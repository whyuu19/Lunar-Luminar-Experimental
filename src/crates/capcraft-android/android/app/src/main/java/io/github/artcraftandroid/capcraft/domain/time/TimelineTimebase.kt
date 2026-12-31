package io.github.artcraftandroid.capcraft.domain.time

import java.math.BigInteger

/**
 * A frame rate stored as an exact rational number.
 *
 * Use [of] so equivalent rates are normalized (for example, 60000/2002 becomes 30000/1001).
 * Floating-point frame rates are presentation values only and must not be used as timeline truth.
 */
data class RationalFrameRate private constructor(
    val numerator: Long,
    val denominator: Long,
) {
    val framesPerSecond: Double
        get() = numerator.toDouble() / denominator.toDouble()

    companion object {
        fun of(numerator: Long, denominator: Long): RationalFrameRate {
            require(numerator > 0L) { "Frame-rate numerator must be positive." }
            require(denominator > 0L) { "Frame-rate denominator must be positive." }
            val divisor = greatestCommonDivisor(numerator, denominator)
            return RationalFrameRate(numerator / divisor, denominator / divisor)
        }

        private fun greatestCommonDivisor(first: Long, second: Long): Long {
            var a = first
            var b = second
            while (b != 0L) {
                val remainder = a % b
                a = b
                b = remainder
            }
            return a
        }
    }
}

/** Zero-based, non-negative timeline frame position. */
@JvmInline
value class FramePosition(val value: Long) : Comparable<FramePosition> {
    init {
        require(value >= 0L) { "Frame position cannot be negative." }
    }

    override fun compareTo(other: FramePosition): Int = value.compareTo(other.value)
}

/** A strictly positive frame count. */
@JvmInline
value class FrameDuration(val value: Long) {
    init {
        require(value > 0L) { "Frame duration must be positive." }
    }
}

/**
 * The single conversion authority between timeline frames and microseconds.
 *
 * Frame-to-time conversion rounds down. Time-to-frame conversion rounds to the nearest frame,
 * with half-frame values rounded upward. All intermediate arithmetic is integer-based to avoid
 * floating-point drift and uses BigInteger to detect values outside the supported Long range.
 */
class TimelineTimebase(val frameRate: RationalFrameRate) {
    fun frameToMicroseconds(position: FramePosition): Long {
        val numerator = BigInteger.valueOf(position.value)
            .multiply(MICROSECONDS_PER_SECOND)
            .multiply(BigInteger.valueOf(frameRate.denominator))
        return numerator.divide(BigInteger.valueOf(frameRate.numerator)).longValueExact()
    }

    fun microsecondsToFrame(microseconds: Long): FramePosition {
        require(microseconds >= 0L) { "Timeline time cannot be negative." }
        val scaled = BigInteger.valueOf(microseconds)
            .multiply(BigInteger.valueOf(frameRate.numerator))
        val denominator = MICROSECONDS_PER_SECOND.multiply(BigInteger.valueOf(frameRate.denominator))
        val rounded = scaled.add(denominator.divide(TWO)).divide(denominator)
        return FramePosition(rounded.longValueExact())
    }

    private companion object {
        val MICROSECONDS_PER_SECOND: BigInteger = BigInteger.valueOf(1_000_000L)
        val TWO: BigInteger = BigInteger.valueOf(2L)
    }
}
