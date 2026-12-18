import React, { useEffect, useRef } from 'react';
import { STANDARD_SKELETON_CONNECTIONS } from '../engine/poseGeometry';
import type { CorrectionArrow, LandmarkType, Point2D, PoseEvaluationResult } from '../engine/types';
import { BRAND_COLORS } from '../engine/types';

export interface PoseDiffOverlayProps {
  evaluation: PoseEvaluationResult | null;
  showDiffOverlay: boolean;
  showFramingGuide: boolean;
  videoWidth?: number;
  videoHeight?: number;
}

interface CoverTransform {
  offsetX: number;
  offsetY: number;
  drawW: number;
  drawH: number;
}

/**
 * Matches CSS `object-fit: cover` exactly so normalized MediaPipe landmarks (0..1 of raw video)
 * project onto the user's actual joints on both portrait phones and landscape screens.
 */
function computeCoverTransform(
  canvasW: number,
  canvasH: number,
  videoW?: number,
  videoH?: number,
): CoverTransform {
  if (!videoW || !videoH || videoW <= 0 || videoH <= 0) {
    return { offsetX: 0, offsetY: 0, drawW: canvasW, drawH: canvasH };
  }
  const scale = Math.max(canvasW / videoW, canvasH / videoH);
  const drawW = videoW * scale;
  const drawH = videoH * scale;
  return {
    offsetX: (canvasW - drawW) * 0.5,
    offsetY: (canvasH - drawH) * 0.5,
    drawW,
    drawH,
  };
}

function toPx(pt: Point2D, tf: CoverTransform) {
  return {
    x: tf.offsetX + pt.x * tf.drawW,
    y: tf.offsetY + pt.y * tf.drawH,
  };
}

function drawCorrectionArrow(
  ctx: CanvasRenderingContext2D,
  arrow: CorrectionArrow,
  tf: CoverTransform,
  w: number,
  h: number,
): void {
  const from = toPx(arrow.fromScreen, tf);
  const rawTo = toPx(arrow.toScreen, tf);
  const dx = rawTo.x - from.x;
  const dy = rawTo.y - from.y;
  const dist = Math.hypot(dx, dy);
  const minLen = 44;

  const to =
    dist < minLen
      ? {
          x: Math.min(w - 18, Math.max(18, from.x + (dist > 1 ? dx / dist : 0) * minLen)),
          y: Math.min(h - 18, Math.max(18, from.y + (dist > 1 ? dy / dist : -1) * minLen)),
        }
      : rawTo;

  const angle = Math.atan2(to.y - from.y, to.x - from.x);
  const headLen = 14;
  const shaftEnd = {
    x: to.x - Math.cos(angle) * headLen * 0.72,
    y: to.y - Math.sin(angle) * headLen * 0.72,
  };

  ctx.lineCap = 'round';
  ctx.strokeStyle = 'rgba(20, 30, 43, 0.75)';
  ctx.lineWidth = 7;
  ctx.beginPath();
  ctx.moveTo(from.x, from.y);
  ctx.lineTo(shaftEnd.x, shaftEnd.y);
  ctx.stroke();

  ctx.strokeStyle = BRAND_COLORS.misalignedCoral;
  ctx.lineWidth = 4;
  ctx.beginPath();
  ctx.moveTo(from.x, from.y);
  ctx.lineTo(shaftEnd.x, shaftEnd.y);
  ctx.stroke();

  const spread = Math.PI / 6;
  ctx.fillStyle = BRAND_COLORS.misalignedCoral;
  ctx.beginPath();
  ctx.moveTo(to.x, to.y);
  ctx.lineTo(to.x - Math.cos(angle - spread) * headLen, to.y - Math.sin(angle - spread) * headLen);
  ctx.lineTo(to.x - Math.cos(angle + spread) * headLen, to.y - Math.sin(angle + spread) * headLen);
  ctx.closePath();
  ctx.fill();

  const label = arrow.shortLabel.trim();
  if (!label) return;
  ctx.font = '600 12px "Plus Jakarta Sans", system-ui, sans-serif';
  const textW = ctx.measureText(label).width;
  const padX = 10;
  const pillW = textW + padX * 2;
  const pillH = 26;
  const bx = Math.min(w - pillW - 10, Math.max(10, (from.x + to.x) * 0.5 - pillW * 0.5));
  const by = Math.min(h - pillH - 10, Math.max(10, Math.min(from.y, to.y) - pillH - 10));

  ctx.fillStyle = BRAND_COLORS.hudDarkGlass;
  ctx.beginPath();
  ctx.roundRect(bx, by, pillW, pillH, 13);
  ctx.fill();
  ctx.strokeStyle = BRAND_COLORS.misalignedCoral;
  ctx.lineWidth = 1.4;
  ctx.stroke();

  ctx.fillStyle = '#FFFFFF';
  ctx.textBaseline = 'middle';
  ctx.fillText(label, bx + padX, by + pillH * 0.5 + 0.5);
}

export const PoseDiffOverlay: React.FC<PoseDiffOverlayProps> = ({
  evaluation,
  showDiffOverlay,
  showFramingGuide,
  videoWidth,
  videoHeight,
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    const rect = canvas.getBoundingClientRect();
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const cw = Math.max(1, Math.round(rect.width * dpr));
    const ch = Math.max(1, Math.round(rect.height * dpr));
    if (canvas.width !== cw || canvas.height !== ch) {
      canvas.width = cw;
      canvas.height = ch;
    }

    const w = rect.width;
    const h = rect.height;
    const tf = computeCoverTransform(w, h, videoWidth, videoHeight);

    ctx.save();
    ctx.scale(dpr, dpr);
    ctx.clearRect(0, 0, w, h);

    if (showFramingGuide) {
      const ix = w * 0.06;
      const iy = h * 0.14;
      ctx.save();
      ctx.strokeStyle = 'rgba(255, 255, 255, 0.55)';
      ctx.lineWidth = 2;
      ctx.setLineDash([16, 11]);
      ctx.beginPath();
      ctx.roundRect(ix, iy, w - ix * 2, h - iy * 2, 24);
      ctx.stroke();
      ctx.restore();
    }

    if (!showDiffOverlay || !evaluation) {
      ctx.restore();
      return;
    }

    // 1. Translucent dashed white target ghost skeleton
    const ghost = evaluation.targetGhostLandmarks;
    if (Object.keys(ghost).length > 0) {
      ctx.save();
      ctx.strokeStyle = 'rgba(255, 255, 255, 0.62)';
      ctx.lineWidth = 3;
      ctx.lineCap = 'round';
      ctx.setLineDash([10, 7]);
      for (const [s, e] of STANDARD_SKELETON_CONNECTIONS) {
        const p1 = ghost[s];
        const p2 = ghost[e];
        if (!p1 || !p2) continue;
        const a = toPx(p1, tf);
        const b = toPx(p2, tf);
        ctx.beginPath();
        ctx.moveTo(a.x, a.y);
        ctx.lineTo(b.x, b.y);
        ctx.stroke();
      }
      ctx.setLineDash([]);
      ctx.strokeStyle = 'rgba(255, 255, 255, 0.55)';
      ctx.lineWidth = 1.5;
      for (const pt of Object.values(ghost)) {
        if (!pt) continue;
        const c = toPx(pt, tf);
        ctx.beginPath();
        ctx.arc(c.x, c.y, 3.5, 0, Math.PI * 2);
        ctx.stroke();
      }
      ctx.restore();
    }

    // 2. Live user skeleton + emerald/coral diff segments
    const user = evaluation.userScreenLandmarks;
    if (Object.keys(user).length > 0) {
      const aligned = evaluation.alignmentScore >= 80 && !evaluation.hasSafetyViolation;
      ctx.strokeStyle = aligned ? 'rgba(34, 197, 94, 0.55)' : 'rgba(255, 255, 255, 0.36)';
      ctx.lineWidth = 3;
      ctx.lineCap = 'round';
      for (const [s, e] of STANDARD_SKELETON_CONNECTIONS) {
        const p1 = user[s];
        const p2 = user[e];
        if (!p1 || !p2 || p1.visibility < 0.22 || p2.visibility < 0.22) continue;
        const a = toPx(p1, tf);
        const b = toPx(p2, tf);
        ctx.beginPath();
        ctx.moveTo(a.x, a.y);
        ctx.lineTo(b.x, b.y);
        ctx.stroke();
      }

      const misalignedJoints = new Set<LandmarkType>();
      for (const diff of evaluation.segmentDiffs) {
        const p1 = user[diff.start];
        const p2 = user[diff.end];
        if (!p1 || !p2) continue;
        if (!diff.isAligned) {
          misalignedJoints.add(diff.start);
          misalignedJoints.add(diff.end);
        }
        const a = toPx(p1, tf);
        const b = toPx(p2, tf);
        const color = diff.isAligned ? BRAND_COLORS.alignedEmerald : BRAND_COLORS.misalignedCoral;

        ctx.strokeStyle = diff.isAligned ? 'rgba(34, 197, 94, 0.28)' : 'rgba(239, 68, 68, 0.28)';
        ctx.lineWidth = 10;
        ctx.beginPath();
        ctx.moveTo(a.x, a.y);
        ctx.lineTo(b.x, b.y);
        ctx.stroke();

        ctx.strokeStyle = color;
        ctx.lineWidth = 4.6;
        ctx.beginPath();
        ctx.moveTo(a.x, a.y);
        ctx.lineTo(b.x, b.y);
        ctx.stroke();
      }

      for (const [key, pt] of Object.entries(user) as Array<[LandmarkType, Point2D]>) {
        if (!pt || pt.visibility < 0.22) continue;
        const c = toPx(pt, tf);
        const isMis = misalignedJoints.has(key);
        const color = isMis ? BRAND_COLORS.misalignedCoral : BRAND_COLORS.alignedEmerald;

        ctx.fillStyle = isMis ? 'rgba(239, 68, 68, 0.32)' : 'rgba(34, 197, 94, 0.32)';
        ctx.beginPath();
        ctx.arc(c.x, c.y, 8, 0, Math.PI * 2);
        ctx.fill();

        ctx.fillStyle = color;
        ctx.beginPath();
        ctx.arc(c.x, c.y, 4.5, 0, Math.PI * 2);
        ctx.fill();

        ctx.fillStyle = '#FFFFFF';
        ctx.beginPath();
        ctx.arc(c.x, c.y, 2, 0, Math.PI * 2);
        ctx.fill();
      }
    }

    // 3. Max 2 prioritized directional coral correction arrows with pill labels
    for (const arrow of evaluation.correctionArrows.slice(0, 2)) {
      drawCorrectionArrow(ctx, arrow, tf, w, h);
    }

    ctx.restore();
  }, [evaluation, showDiffOverlay, showFramingGuide, videoWidth, videoHeight]);

  return <canvas ref={canvasRef} className="pose-diff-overlay" aria-hidden="true" />;
};
