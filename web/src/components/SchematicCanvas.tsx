import React, { useEffect, useRef } from 'react';
import {
  applyBreathingMotion,
  interpolateSkeletonFK,
  mirrorCanonicalSkeleton,
} from '../engine/poseGeometry';
import type { BodySide, Chapter, CompleteSkeleton, LandmarkType, Point2D } from '../engine/types';
import { BRAND_COLORS, CHAPTER_PALETTES } from '../engine/types';

export interface SchematicCanvasProps {
  poseId: string;
  skeleton: CompleteSkeleton;
  previousSkeleton?: CompleteSkeleton;
  side?: BodySide;
  previousSide?: BodySide;
  transitionProgress?: number; // 0..1 smooth FK morph
  chapter: Chapter;
  focusJoints?: LandmarkType[];
  breathCycleFraction?: number; // 0..1 continuous breath wave
  animateBreathing?: boolean;
  showAura?: boolean;
  showMat?: boolean;
  className?: string;
}

interface Pt {
  x: number;
  y: number;
}

function hexToRgba(hex: string, alpha: number): string {
  const clean = hex.replace('#', '');
  const r = parseInt(clean.slice(0, 2), 16);
  const g = parseInt(clean.slice(2, 4), 16);
  const b = parseInt(clean.slice(4, 6), 16);
  return `rgba(${r}, ${g}, ${b}, ${alpha})`;
}

function drawTaperedLimb(
  ctx: CanvasRenderingContext2D,
  p1: Pt,
  p2: Pt,
  r1: number,
  r2: number,
  fill: string,
): void {
  ctx.fillStyle = fill;
  ctx.beginPath();
  ctx.arc(p1.x, p1.y, r1, 0, Math.PI * 2);
  ctx.fill();

  ctx.beginPath();
  ctx.arc(p2.x, p2.y, r2, 0, Math.PI * 2);
  ctx.fill();

  const dx = p2.x - p1.x;
  const dy = p2.y - p1.y;
  const dist = Math.hypot(dx, dy);
  if (dist <= 0.5) return;

  const nx = -dy / dist;
  const ny = dx / dist;
  ctx.beginPath();
  ctx.moveTo(p1.x + nx * r1, p1.y + ny * r1);
  ctx.lineTo(p2.x + nx * r2, p2.y + ny * r2);
  ctx.lineTo(p2.x - nx * r2, p2.y - ny * r2);
  ctx.lineTo(p1.x - nx * r1, p1.y - ny * r1);
  ctx.closePath();
  ctx.fill();
}

function drawSculptedTorso(
  ctx: CanvasRenderingContext2D,
  lSh: Pt,
  rSh: Pt,
  lHip: Pt,
  rHip: Pt,
  unit: number,
  fill: string,
): void {
  const shMid = { x: (lSh.x + rSh.x) * 0.5, y: (lSh.y + rSh.y) * 0.5 };
  const hipMid = { x: (lHip.x + rHip.x) * 0.5, y: (lHip.y + rHip.y) * 0.5 };
  const adx = hipMid.x - shMid.x;
  const ady = hipMid.y - shMid.y;
  const alen = Math.max(Math.hypot(adx, ady), 1);
  const ux = adx / alen;
  const uy = ady / alen;
  const px = -uy;
  const py = ux;

  const shSpread = Math.hypot(rSh.x - lSh.x, rSh.y - lSh.y) * 0.5;
  const hipSpread = Math.hypot(rHip.x - lHip.x, rHip.y - lHip.y) * 0.5;

  const topHw = Math.max(shSpread + 0.055 * unit, 0.145 * unit);
  const botHw = Math.max(hipSpread + 0.048 * unit, 0.135 * unit);
  const waistHw = Math.max(Math.min(topHw, botHw) * 0.78, 0.105 * unit);

  const topL = { x: shMid.x - px * topHw, y: shMid.y - py * topHw };
  const topR = { x: shMid.x + px * topHw, y: shMid.y + py * topHw };
  const wMid = { x: shMid.x + adx * 0.56, y: shMid.y + ady * 0.56 };
  const wL = { x: wMid.x - px * waistHw, y: wMid.y - py * waistHw };
  const wR = { x: wMid.x + px * waistHw, y: wMid.y + py * waistHw };
  const botL = { x: hipMid.x - px * botHw, y: hipMid.y - py * botHw };
  const botR = { x: hipMid.x + px * botHw, y: hipMid.y + py * botHw };
  const topCrown = { x: shMid.x - ux * 0.06 * unit, y: shMid.y - uy * 0.06 * unit };
  const botPelvis = { x: hipMid.x + ux * 0.09 * unit, y: hipMid.y + uy * 0.09 * unit };

  ctx.fillStyle = fill;
  ctx.beginPath();
  ctx.moveTo(topL.x, topL.y);
  ctx.quadraticCurveTo(topCrown.x, topCrown.y, topR.x, topR.y);
  ctx.quadraticCurveTo(wR.x, wR.y, botR.x, botR.y);
  ctx.quadraticCurveTo(botPelvis.x, botPelvis.y, botL.x, botL.y);
  ctx.quadraticCurveTo(wL.x, wL.y, topL.x, topL.y);
  ctx.closePath();
  ctx.fill();

  for (const [p, r] of [
    [lSh, 0.076 * unit],
    [rSh, 0.076 * unit],
    [lHip, 0.104 * unit],
    [rHip, 0.104 * unit],
  ] as const) {
    ctx.beginPath();
    ctx.arc(p.x, p.y, r, 0, Math.PI * 2);
    ctx.fill();
  }
}

function computePoseTransform(skel: CompleteSkeleton, width: number, height: number, showMat: boolean) {
  const shMid = {
    x: (skel.LEFT_SHOULDER.x + skel.RIGHT_SHOULDER.x) * 0.5,
    y: (skel.LEFT_SHOULDER.y + skel.RIGHT_SHOULDER.y) * 0.5,
  };
  const hipMid = {
    x: (skel.LEFT_HIP.x + skel.RIGHT_HIP.x) * 0.5,
    y: (skel.LEFT_HIP.y + skel.RIGHT_HIP.y) * 0.5,
  };
  const torsoLen = Math.max(Math.hypot(shMid.x - hipMid.x, shMid.y - hipMid.y), 0.25);

  const headM = 0.22 * torsoLen;
  const limbM = 0.18 * torsoLen;
  let minX = Infinity;
  let maxX = -Infinity;
  let minY = Infinity;
  let maxY = -Infinity;

  for (const [k, v] of Object.entries(skel) as Array<[LandmarkType, Point2D]>) {
    const m = k === 'NOSE' ? headM : limbM;
    minX = Math.min(minX, v.x - m);
    maxX = Math.max(maxX, v.x + m);
    minY = Math.min(minY, v.y - m);
    maxY = Math.max(maxY, v.y + m);
  }

  const spanX = Math.max(maxX - minX, 0.35);
  const spanY = Math.max(maxY - minY, 0.35);
  const padX = width * 0.11;
  const padTop = height * 0.1;
  const padBot = height * (showMat ? 0.14 : 0.1);
  const scale = Math.min((width - 2 * padX) / spanX, (height - padTop - padBot) / spanY);
  const cx = width * 0.5 - (minX + maxX) * 0.5 * scale;
  const matY = height - height * 0.1;

  // Ground the lowest limb cleanly onto the stationary yoga mat baseline when mat is shown
  const lowestSkelY = Math.max(...Object.values(skel).map((v) => v.y)) + 0.08 * torsoLen;
  const cy = showMat
    ? matY - lowestSkelY * scale
    : padTop + (height - padTop - padBot) * 0.5 - (minY + maxY) * 0.5 * scale;

  return { scale, cx, cy, torsoLen, matY };
}

export function drawSchematicOnCanvas(
  ctx: CanvasRenderingContext2D,
  width: number,
  height: number,
  options: {
    poseId: string;
    targetSkel: CompleteSkeleton;
    prevSkel?: CompleteSkeleton;
    transitionProgress: number;
    chapter: Chapter;
    focusJoints?: LandmarkType[];
    breathPhase01: number;
    showAura: boolean;
    showMat: boolean;
  },
): void {
  const {
    poseId,
    targetSkel,
    prevSkel,
    transitionProgress,
    chapter,
    focusJoints,
    breathPhase01,
    showAura,
    showMat,
  } = options;
  const pal = CHAPTER_PALETTES[chapter];

  ctx.clearRect(0, 0, width, height);

  const isMorphing = prevSkel !== undefined && transitionProgress < 0.999;
  const rawSkel = isMorphing
    ? interpolateSkeletonFK(prevSkel, targetSkel, transitionProgress)
    : applyBreathingMotion(targetSkel, poseId, breathPhase01);

  // Smoothly interpolate camera transform between previous & target pose to eliminate zoom/ground jitter
  const t2 = computePoseTransform(targetSkel, width, height, showMat);
  let scale = t2.scale;
  let cx = t2.cx;
  let cy = t2.cy;
  const matY = t2.matY;

  if (isMorphing && prevSkel) {
    const t1 = computePoseTransform(prevSkel, width, height, showMat);
    const e =
      transitionProgress < 0.5
        ? 4 * transitionProgress * transitionProgress * transitionProgress
        : 1 - Math.pow(-2 * transitionProgress + 2, 3) / 2;
    scale = t1.scale + (t2.scale - t1.scale) * e;
    cx = t1.cx + (t2.cx - t1.cx) * e;
    // Keep lowest point of morphing figure cleanly resting on the stationary mat
    const lowestMorphY =
      Math.max(...Object.values(rawSkel).map((v) => v.y)) + 0.08 * (t1.torsoLen + (t2.torsoLen - t1.torsoLen) * e);
    cy = showMat ? matY - lowestMorphY * scale : t1.cy + (t2.cy - t1.cy) * e;
  }

  const shMidRaw = {
    x: (rawSkel.LEFT_SHOULDER.x + rawSkel.RIGHT_SHOULDER.x) * 0.5,
    y: (rawSkel.LEFT_SHOULDER.y + rawSkel.RIGHT_SHOULDER.y) * 0.5,
  };
  const hipMidRaw = {
    x: (rawSkel.LEFT_HIP.x + rawSkel.RIGHT_HIP.x) * 0.5,
    y: (rawSkel.LEFT_HIP.y + rawSkel.RIGHT_HIP.y) * 0.5,
  };
  const unit = Math.max(Math.hypot(shMidRaw.x - hipMidRaw.x, shMidRaw.y - hipMidRaw.y), 0.25) * scale;

  const pt = (k: LandmarkType): Pt => ({
    x: cx + rawSkel[k].x * scale,
    y: cy + rawSkel[k].y * scale,
  });

  // 1. Feathered breathing radial gradient aura (smoothly clamped inside canvas)
  if (showAura) {
    const tcx = (pt('LEFT_SHOULDER').x + pt('RIGHT_SHOULDER').x + pt('LEFT_HIP').x + pt('RIGHT_HIP').x) * 0.25;
    const tcy = (pt('LEFT_SHOULDER').y + pt('RIGHT_SHOULDER').y + pt('LEFT_HIP').y + pt('RIGHT_HIP').y) * 0.25;
    const maxR = Math.max(24, Math.min(tcx - 8, width - tcx - 8, tcy - 8, height - tcy - 8));
    const outerR = Math.min(Math.min(width, height) * (0.31 + 0.085 * breathPhase01), maxR);
    const grad = ctx.createRadialGradient(tcx, tcy, outerR * 0.12, tcx, tcy, outerR);
    grad.addColorStop(0, hexToRgba(pal.tab, 0.58));
    grad.addColorStop(0.55, hexToRgba(pal.tab, 0.34));
    grad.addColorStop(1, hexToRgba(pal.tab, 0));
    ctx.fillStyle = grad;
    ctx.beginPath();
    ctx.arc(tcx, tcy, outerR, 0, Math.PI * 2);
    ctx.fill();
  }

  // 2. Stationary editorial yoga mat strip
  if (showMat) {
    const matW = width * 0.74;
    const mx0 = (width - matW) * 0.5;
    ctx.fillStyle = hexToRgba(pal.outline, 0.75);
    ctx.beginPath();
    ctx.roundRect(mx0, matY, matW, 6, 3);
    ctx.fill();

    ctx.fillStyle = hexToRgba(pal.accent, 0.35);
    ctx.beginPath();
    ctx.roundRect(mx0 + 18, matY + 1.5, matW - 36, 3, 1.5);
    ctx.fill();
  }

  // 3. Sculpted minimalist deep-navy schematic silhouette
  const navy = BRAND_COLORS.silhouetteNavy;

  for (const side of ['LEFT', 'RIGHT'] as const) {
    const hip = pt(`${side}_HIP`);
    const knee = pt(`${side}_KNEE`);
    const ankle = pt(`${side}_ANKLE`);
    const heel = pt(`${side}_HEEL`);
    const foot = pt(`${side}_FOOT_INDEX`);
    drawTaperedLimb(ctx, hip, knee, 0.105 * unit, 0.072 * unit, navy);
    drawTaperedLimb(ctx, knee, ankle, 0.07 * unit, 0.044 * unit, navy);
    drawTaperedLimb(ctx, ankle, heel, 0.042 * unit, 0.036 * unit, navy);
    drawTaperedLimb(ctx, heel, foot, 0.038 * unit, 0.024 * unit, navy);
    drawTaperedLimb(ctx, ankle, foot, 0.04 * unit, 0.024 * unit, navy);
  }

  drawSculptedTorso(ctx, pt('LEFT_SHOULDER'), pt('RIGHT_SHOULDER'), pt('LEFT_HIP'), pt('RIGHT_HIP'), unit, navy);

  const shMid = {
    x: (pt('LEFT_SHOULDER').x + pt('RIGHT_SHOULDER').x) * 0.5,
    y: (pt('LEFT_SHOULDER').y + pt('RIGHT_SHOULDER').y) * 0.5,
  };
  const nose = pt('NOSE');
  drawTaperedLimb(ctx, shMid, nose, 0.082 * unit, 0.056 * unit, navy);
  ctx.fillStyle = navy;
  ctx.beginPath();
  ctx.arc(nose.x, nose.y, 0.162 * unit, 0, Math.PI * 2);
  ctx.fill();

  for (const side of ['LEFT', 'RIGHT'] as const) {
    const sh = pt(`${side}_SHOULDER`);
    const elb = pt(`${side}_ELBOW`);
    const wri = pt(`${side}_WRIST`);
    drawTaperedLimb(ctx, sh, elb, 0.072 * unit, 0.054 * unit, navy);
    drawTaperedLimb(ctx, elb, wri, 0.052 * unit, 0.036 * unit, navy);
    const dx = wri.x - elb.x;
    const dy = wri.y - elb.y;
    const flen = Math.hypot(dx, dy);
    if (flen > 1) {
      const tip = { x: wri.x + (dx / flen) * 0.095 * unit, y: wri.y + (dy / flen) * 0.095 * unit };
      drawTaperedLimb(ctx, wri, tip, 0.035 * unit, 0.022 * unit, navy);
    }
  }

  // 4. Subtle emerald alignment focus rings on key joints (hidden while morphing)
  if (focusJoints && focusJoints.length > 0 && !isMorphing) {
    const pulse = 0.5 + 0.5 * breathPhase01;
    for (const jk of focusJoints) {
      const jp = pt(jk);
      const outerR = 9 + 4 * pulse;
      ctx.strokeStyle = hexToRgba(BRAND_COLORS.alignedEmerald, 0.5 + 0.35 * pulse);
      ctx.lineWidth = 2;
      ctx.beginPath();
      ctx.arc(jp.x, jp.y, outerR, 0, Math.PI * 2);
      ctx.stroke();

      ctx.fillStyle = BRAND_COLORS.alignedEmerald;
      ctx.beginPath();
      ctx.arc(jp.x, jp.y, 4, 0, Math.PI * 2);
      ctx.fill();

      ctx.strokeStyle = '#FFFFFF';
      ctx.lineWidth = 1.2;
      ctx.stroke();
    }
  }
}

export const SchematicCanvas: React.FC<SchematicCanvasProps> = ({
  poseId,
  skeleton,
  previousSkeleton,
  side = 'NONE',
  previousSide = 'NONE',
  transitionProgress = 1,
  chapter,
  focusJoints,
  breathCycleFraction,
  animateBreathing = false,
  showAura = true,
  showMat = true,
  className = '',
}) => {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const propsRef = useRef({
    poseId,
    skeleton,
    previousSkeleton,
    side,
    previousSide,
    transitionProgress,
    chapter,
    focusJoints,
    breathCycleFraction,
    animateBreathing,
    showAura,
    showMat,
  });
  propsRef.current = {
    poseId,
    skeleton,
    previousSkeleton,
    side,
    previousSide,
    transitionProgress,
    chapter,
    focusJoints,
    breathCycleFraction,
    animateBreathing,
    showAura,
    showMat,
  };

  useEffect(() => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;

    let rafId = 0;
    const startTs = performance.now();

    const render = (now: number) => {
      const p = propsRef.current;
      const rect = canvas.getBoundingClientRect();
      const dpr = Math.min(window.devicePixelRatio || 1, 2);
      const targetW = Math.max(1, Math.round(rect.width * dpr));
      const targetH = Math.max(1, Math.round(rect.height * dpr));

      if (canvas.width !== targetW || canvas.height !== targetH) {
        canvas.width = targetW;
        canvas.height = targetH;
      }

      ctx.save();
      ctx.scale(dpr, dpr);

      let breathPhase01 = 0.35;
      if (p.breathCycleFraction !== undefined) {
        const f = p.breathCycleFraction;
        breathPhase01 =
          f < 0.46
            ? 0.5 - 0.5 * Math.cos(Math.PI * (f / 0.46))
            : 0.5 + 0.5 * Math.cos(Math.PI * ((f - 0.46) / 0.54));
      } else if (p.animateBreathing) {
        const elapsed = (now - startTs) / 5000;
        breathPhase01 = 0.5 - 0.5 * Math.cos(elapsed * Math.PI * 2);
      }

      const targetSkel = p.side === 'LEFT' ? mirrorCanonicalSkeleton(p.skeleton) : p.skeleton;
      const prevSkel = p.previousSkeleton
        ? p.previousSide === 'LEFT'
          ? mirrorCanonicalSkeleton(p.previousSkeleton)
          : p.previousSkeleton
        : undefined;

      drawSchematicOnCanvas(ctx, rect.width, rect.height, {
        poseId: p.poseId,
        targetSkel,
        prevSkel,
        transitionProgress: p.transitionProgress,
        chapter: p.chapter,
        focusJoints: p.focusJoints,
        breathPhase01,
        showAura: p.showAura,
        showMat: p.showMat,
      });

      ctx.restore();

      if (p.animateBreathing) {
        rafId = requestAnimationFrame(render);
      }
    };

    rafId = requestAnimationFrame(render);
    return () => cancelAnimationFrame(rafId);
  }, [
    poseId,
    skeleton,
    previousSkeleton,
    side,
    previousSide,
    transitionProgress,
    chapter,
    focusJoints,
    breathCycleFraction,
    animateBreathing,
    showAura,
    showMat,
  ]);

  return <canvas ref={canvasRef} className={`schematic-canvas ${className}`} aria-hidden="true" />;
};
