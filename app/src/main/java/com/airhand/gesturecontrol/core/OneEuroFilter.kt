package com.airhand.gesturecontrol.core

import kotlin.math.PI
import kotlin.math.abs

/**
 * 1€ (One Euro) adaptive low-pass filter for silky-smooth yet low-latency cursor tracking.
 * Slow movements are heavily smoothed to kill jitter; fast movements snap immediately.
 */
class OneEuroFilter(
    private var minCutoff: Float = 1.2f,
    private var beta: Float = 0.35f,
    private val dCutoff: Float = 1.0f
) {
    private var lastValue: Float? = null
    private var lastDerivative: Float = 0f
    private var lastTimeSec: Double? = null

    fun configure(minCutoff: Float, beta: Float) {
        this.minCutoff = minCutoff.coerceAtLeast(0.1f)
        this.beta = beta.coerceAtLeast(0.0f)
    }

    fun filter(value: Float, timestampMs: Long): Float {
        val timeSec = timestampMs / 1000.0
        val prevValue = lastValue
        val prevTime = lastTimeSec

        if (prevValue == null || prevTime == null) {
            lastValue = value
            lastTimeSec = timeSec
            lastDerivative = 0f
            return value
        }

        val dt = (timeSec - prevTime).coerceIn(0.001, 0.5).toFloat()
        val derivative = (value - prevValue) / dt
        val edValue = lowPass(derivative, lastDerivative, alpha(dCutoff, dt))
        val cutoff = minCutoff + beta * abs(edValue)
        val filtered = lowPass(value, prevValue, alpha(cutoff, dt))

        lastValue = filtered
        lastDerivative = edValue
        lastTimeSec = timeSec
        return filtered
    }

    fun reset() {
        lastValue = null
        lastDerivative = 0f
        lastTimeSec = null
    }

    private fun alpha(cutoff: Float, dt: Float): Float {
        val tau = 1.0f / (2.0f * PI.toFloat() * cutoff)
        return 1.0f / (1.0f + tau / dt)
    }

    private fun lowPass(current: Float, previous: Float, alpha: Float): Float {
        return alpha * current + (1f - alpha) * previous
    }
}
