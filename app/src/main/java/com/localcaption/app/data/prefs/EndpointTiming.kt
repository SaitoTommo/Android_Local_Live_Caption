package com.localcaption.app.data.prefs

/** One timing profile for Smart Turn across all audio sources. */
data class EndpointTiming(
    val candidateMs: Int = 240,
    val timeoutMs: Int = 700,
    val maxCueMs: Int = 6000,
) {
    fun sanitized(): EndpointTiming {
        val pause = candidateMs.coerceIn(CANDIDATE_RANGE)
        return copy(
            candidateMs = pause,
            timeoutMs = timeoutMs.coerceIn(maxOf(pause, MIN_TIMEOUT)..MAX_TIMEOUT),
            maxCueMs = maxCueMs.coerceIn(CUE_RANGE),
        )
    }

    companion object {
        val CANDIDATE_RANGE = 100..1000
        const val MIN_TIMEOUT = 300
        const val MAX_TIMEOUT = 5000
        val CUE_RANGE = 2000..20000
    }
}
