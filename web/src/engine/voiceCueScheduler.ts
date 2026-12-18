export const DEFAULT_MIN_CUE_COOLDOWN_MS = 9000;
export const DEFAULT_MIN_VIOLATION_PERSISTENCE_MS = 1800;

/**
 * Calm anti-spam spoken coaching scheduler enforcing >= 1800ms continuous violation persistence,
 * >= 9000ms cooldown between correction whispers, and single gentle alignment confirmation per step.
 */
export class VoiceCueScheduler {
  private readonly minCueCooldownMs: number;
  private readonly minViolationPersistenceMs: number;

  private lastSpokenCueAtMs: number | null = null;
  private pendingRuleId: string | null = null;
  private pendingRuleSinceMs: number | null = null;
  private alignedConfirmationSpoken = false;

  constructor(
    minCueCooldownMs = DEFAULT_MIN_CUE_COOLDOWN_MS,
    minViolationPersistenceMs = DEFAULT_MIN_VIOLATION_PERSISTENCE_MS,
  ) {
    this.minCueCooldownMs = Math.max(0, minCueCooldownMs);
    this.minViolationPersistenceMs = Math.max(0, minViolationPersistenceMs);
  }

  resetForStep(): void {
    this.lastSpokenCueAtMs = null;
    this.pendingRuleId = null;
    this.pendingRuleSinceMs = null;
    this.alignedConfirmationSpoken = false;
  }

  onViolation(ruleId: string | null, cue: string | null, nowMs: number): string | null {
    if (!ruleId || !cue || !ruleId.trim() || !cue.trim()) {
      this.pendingRuleId = null;
      this.pendingRuleSinceMs = null;
      return null;
    }

    if (ruleId !== this.pendingRuleId) {
      this.pendingRuleId = ruleId;
      this.pendingRuleSinceMs = nowMs;
    }

    const sinceMs = this.pendingRuleSinceMs ?? nowMs;
    if (nowMs < sinceMs) {
      this.pendingRuleSinceMs = nowMs;
      return null;
    }

    if (nowMs - sinceMs < this.minViolationPersistenceMs) {
      return null;
    }

    if (this.lastSpokenCueAtMs !== null && nowMs - this.lastSpokenCueAtMs < this.minCueCooldownMs) {
      return null;
    }

    this.lastSpokenCueAtMs = nowMs;
    return cue;
  }

  onAligned(breaths: number): string | null {
    this.pendingRuleId = null;
    this.pendingRuleSinceMs = null;

    if (this.alignedConfirmationSpoken) return null;
    this.alignedConfirmationSpoken = true;

    const safeBreaths = Math.max(1, breaths);
    const unit = safeBreaths === 1 ? 'breath' : 'breaths';
    return `Lovely alignment... hold softly for ${safeBreaths} ${unit}.`;
  }
}
