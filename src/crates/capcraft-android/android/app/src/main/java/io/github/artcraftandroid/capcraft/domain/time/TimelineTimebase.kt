package io.github.artcraftandroid.capcraft.domain.time

import java.math.BigInteger

/**
 * Exact rational frame rate. Equivalent fractions are normalized at construction time.
 * Floating-point framesPerSecond is presentation-only and must never define timeline truth.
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

/** Zero-based, non-negative timeline or source frame position. */
@JvmInline
value class FramePosition(val value: Long) : Comparable<FramePosition> {
    init { require(value >= 0L) { "Frame position cannot be negative." } }
    override fun compareTo(other: FramePosition): Int = value.compareTo(other.value)
}

/** A strictly positive frame count. */
@JvmInline
value class FrameDuration(val value: Long) {
    init { require(value > 0L) { "Frame duration must be positive." } }
}

/**
 * Centralized frame/time conversion policy.
 *
 * Frame boundary -> microseconds: floor, using exact integer arithmetic.
 * Microseconds -> nearest frame: nearest integer, with exact half-frame values rounded upward.
 * Explicit floor/ceiling conversions are available when a caller needs interval containment.
 * BigInteger intermediates prevent silent overflow; an unsupported Long result throws.
 */
class TimelineTimebase(val frameRate: RationalFrameRate) {
    fun frameToMicroseconds(position: FramePosition): Long {
        val numerator = BigInteger.valueOf(position.value)
            .multiply(MICROSECONDS_PER_SECOND)
            .multiply(BigInteger.valueOf(frameRate.denominator))
        return numerator.divide(BigInteger.valueOf(frameRate.numerator)).longValueExact()
    }

    /** Duration between two frame boundaries, preserving the boundary-floor policy. */
    fun frameDurationToMicroseconds(start: FramePosition, duration: FrameDuration): Long {
        val end = FramePosition(Math.addExact(start.value, duration.value))
        return Math.subtractExact(frameToMicroseconds(end), frameToMicroseconds(start))
    }

    /** Nearest frame; exact half-frame values round upward. */
    fun microsecondsToFrame(microseconds: Long): FramePosition {
        require(microseconds >= 0L) { "Timeline time cannot be negative." }
        val scaled = BigInteger.valueOf(microseconds)
            .multiply(BigInteger.valueOf(frameRate.numerator))
        val denominator = MICROSECONDS_PER_SECOND.multiply(BigInteger.valueOf(frameRate.denominator))
        val rounded = scaled.add(denominator.divide(TWO)).divide(denominator)
        return FramePosition(rounded.longValueExact())
    }

    /** Greatest frame boundary not later than the supplied time. */
    fun microsecondsToFrameFloor(microseconds: Long): FramePosition {
        require(microseconds >= 0L) { "Timeline time cannot be negative." }
        val scaled = BigInteger.valueOf(microseconds)
            .multiply(BigInteger.valueOf(frameRate.numerator))
        val denominator = MICROSECONDS_PER_SECOND.multiply(BigInteger.valueOf(frameRate.denominator))
        return FramePosition(scaled.divide(denominator).longValueExact())
    }

    /** Least frame boundary not earlier than the supplied time. */
    fun microsecondsToFrameCeiling(microseconds: Long): FramePosition {
        require(microseconds >= 0L) { "Timeline time cannot be negative." }
        val scaled = BigInteger.valueOf(microseconds)
            .multiply(BigInteger.valueOf(frameRate.numerator))
        val denominator = MICROSECONDS_PER_SECOND.multiply(BigInteger.valueOf(frameRate.denominator))
        val quotientAndRemainder = scaled.divideAndRemainder(denominator)
        val roundedUp = if (quotientAndRemainder[1] == BigInteger.ZERO) {
            quotientAndRemainder[0]
        } else {
            quotientAndRemainder[0].add(BigInteger.ONE)
        }
        return FramePosition(roundedUp.longValueExact())
    }

    private companion object {
        val MICROSECONDS_PER_SECOND: BigInteger = BigInteger.valueOf(1_000_000L)
        val TWO: BigInteger = BigInteger.valueOf(2L)
    }
}
