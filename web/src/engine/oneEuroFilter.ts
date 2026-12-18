import type { LandmarkMap, LandmarkType, PoseFrame } from './types';

/**
 * Adaptive 1D low-pass One-Euro filter (Casiez et al., CHI 2012).
 * Reduces landmark jitter during static holds while staying responsive during transitions.
 */
export class OneEuroFilter {
  private readonly minCutoff: number;
  private readonly beta: number;
  private readonly dCutoff: number;

  private lastTimestampMs: number | null = null;
  private xPrev = 0;
  private dxPrev = 0;

  constructor(minCutoff = 1.2, beta = 0.08, dCutoff = 1.0) {
    if (minCutoff <= 0) throw new Error(`minCutoff must be > 0, was ${minCutoff}`);
    if (beta < 0) throw new Error(`beta must be >= 0, was ${beta}`);
    if (dCutoff <= 0) throw new Error(`dCutoff must be > 0, was ${dCutoff}`);
    this.minCutoff = minCutoff;
    this.beta = beta;
    this.dCutoff = dCutoff;
  }

  filter(value: number, timestampMs: number): number {
    if (!Number.isFinite(value)) return this.xPrev;

    if (this.lastTimestampMs === null || timestampMs < this.lastTimestampMs) {
      this.lastTimestampMs = timestampMs;
      this.xPrev = value;
      this.dxPrev = 0;
      return value;
    }

    const dtMs = timestampMs - this.lastTimestampMs;
    if (dtMs === 0) return this.xPrev;

    const dtSeconds = dtMs / 1000;
    const dx = (value - this.xPrev) / dtSeconds;
    const alphaD = this.smoothingFactor(dtSeconds, this.dCutoff);
    const dxHat = alphaD * dx + (1 - alphaD) * this.dxPrev;

    const cutoff = this.minCutoff + this.beta * Math.abs(dxHat);
    const alpha = this.smoothingFactor(dtSeconds, cutoff);
    const xHat = alpha * value + (1 - alpha) * this.xPrev;

    this.lastTimestampMs = timestampMs;
    this.xPrev = xHat;
    this.dxPrev = dxHat;
    return xHat;
  }

  reset(): void {
    this.lastTimestampMs = null;
    this.xPrev = 0;
    this.dxPrev = 0;
  }

  private smoothingFactor(dtSeconds: number, cutoffHz: number): number {
    const r = 2 * Math.PI * cutoffHz * dtSeconds;
    return r / (r + 1);
  }
}

export class PoseLandmarkSmoother {
  private readonly minCutoff: number;
  private readonly beta: number;
  private readonly dCutoff: number;
  private readonly xFilters = new Map<LandmarkType, OneEuroFilter>();
  private readonly yFilters = new Map<LandmarkType, OneEuroFilter>();

  constructor(minCutoff = 1.2, beta = 0.08, dCutoff = 1.0) {
    this.minCutoff = minCutoff;
    this.beta = beta;
    this.dCutoff = dCutoff;
  }

  smooth(frame: PoseFrame): PoseFrame {
    const entries = Object.entries(frame.landmarks) as Array<[LandmarkType, { x: number; y: number; visibility: number }]>;
    if (entries.length === 0) return frame;

    const smoothed: LandmarkMap = {};
    for (const [landmark, point] of entries) {
      let xf = this.xFilters.get(landmark);
      if (!xf) {
        xf = new OneEuroFilter(this.minCutoff, this.beta, this.dCutoff);
        this.xFilters.set(landmark, xf);
      }
      let yf = this.yFilters.get(landmark);
      if (!yf) {
        yf = new OneEuroFilter(this.minCutoff, this.beta, this.dCutoff);
        this.yFilters.set(landmark, yf);
      }
      smoothed[landmark] = {
        x: xf.filter(point.x, frame.timestampMs),
        y: yf.filter(point.y, frame.timestampMs),
        visibility: point.visibility,
      };
    }

    return { ...frame, landmarks: smoothed };
  }

  reset(): void {
    this.xFilters.clear();
    this.yFilters.clear();
  }
}
