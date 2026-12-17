package com.yogacoach.session

/**
 * Pure-Kotlin anti-spam scheduler for spoken yoga coaching cues.
 *
 * Enforces:
 * - Minimum [minViolationPersistenceMs] (default 900ms) continuous persistence of a violation
 *   before speaking a correction cue, preventing chatter during brief pose transitions.
 * - Minimum [minCueCooldownMs] (default 4500ms) cooldown between spoken correction cues.
 * - Single alignment confirmation per step/side until [resetForStep] is called.
 */
class VoiceCueScheduler(
    private val minCueCooldownMs: Long = DEFAULT_MIN_CUE_COOLDOWN_MS,
    private val minViolationPersistenceMs: Long = DEFAULT_MIN_VIOLATION_PERSISTENCE_MS,
) {
    companion object {
        const val DEFAULT_MIN_CUE_COOLDOWN_MS = 4500L
        const val DEFAULT_MIN_VIOLATION_PERSISTENCE_MS = 900L
    }

    init {
        require(minCueCooldownMs >= 0L) { "minCueCooldownMs must be >= 0L" }
        require(minViolationPersistenceMs >= 0L) { "minViolationPersistenceMs must be >= 0L" }
    }

    private var lastSpokenCueAtMs: Long? = null
    private var pendingRuleId: String? = null
    private var pendingRuleSinceMs: Long? = null
    private var alignedConfirmationSpoken: Boolean = false

    fun resetForStep() {
        lastSpokenCueAtMs = null
        pendingRuleId = null
        pendingRuleSinceMs = null
        alignedConfirmationSpoken = false
    }

    /**
     * Records the current top alignment violation (or null if none) at [nowMs].
     * Returns the spoken correction cue string if persistence and cooldown gates pass,
     * otherwise null.
     */
    fun onViolation(ruleId: String?, cue: String?, nowMs: Long): String? {
        if (ruleId.isNullOrBlank() || cue.isNullOrBlank()) {
            pendingRuleId = null
            pendingRuleSinceMs = null
            return null
        }

        if (ruleId != pendingRuleId) {
            pendingRuleId = ruleId
            pendingRuleSinceMs = nowMs
        }

        val sinceMs = pendingRuleSinceMs ?: nowMs
        if (nowMs < sinceMs) {
            pendingRuleSinceMs = nowMs
            return null
        }

        val persistedMs = nowMs - sinceMs
        if (persistedMs < minViolationPersistenceMs) {
            return null
        }

        val lastSpoken = lastSpokenCueAtMs
        if (lastSpoken != null && (nowMs - lastSpoken) < minCueCooldownMs) {
            return null
        }

        lastSpokenCueAtMs = nowMs
        return cue
    }

    /**
     * Called when the user reaches aligned posture for the active step/side.
     * Clears any pending violation persistence and speaks alignment confirmation once per step.
     */
    fun onAligned(breaths: Int, nowMs: Long): String? {
        pendingRuleId = null
        pendingRuleSinceMs = null

        if (alignedConfirmationSpoken) {
            return null
        }

        alignedConfirmationSpoken = true
        val safeBreaths = breaths.coerceAtLeast(1)
        val unit = if (safeBreaths == 1) "breath" else "breaths"
        return "Great alignment. Hold for $safeBreaths $unit."
    }
}
