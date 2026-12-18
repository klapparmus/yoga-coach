import React from 'react';

export interface BreathRingProps {
  progress: number; // 0..1
  remainingSeconds: number;
  accentColor: string;
  trackColor: string;
  size?: number;
  darkSurface?: boolean;
}

export const BreathRing: React.FC<BreathRingProps> = ({
  progress,
  remainingSeconds,
  accentColor,
  trackColor,
  size = 84,
  darkSurface = false,
}) => {
  const stroke = 6.5;
  const r = (size - stroke) * 0.5;
  const circ = 2 * Math.PI * r;
  const clamped = Math.min(1, Math.max(0, progress));
  const dashOffset = circ * (1 - clamped);

  const label =
    remainingSeconds >= 60
      ? `${Math.floor(remainingSeconds / 60)}:${String(remainingSeconds % 60).padStart(2, '0')}`
      : `${remainingSeconds}s`;

  return (
    <div className="breath-ring" style={{ width: size, height: size }}>
      <svg width={size} height={size} viewBox={`0 0 ${size} ${size}`}>
        <circle
          cx={size / 2}
          cy={size / 2}
          r={r}
          fill="none"
          stroke={darkSurface ? 'rgba(255,255,255,0.22)' : trackColor}
          strokeWidth={stroke}
        />
        <circle
          cx={size / 2}
          cy={size / 2}
          r={r}
          fill="none"
          stroke={accentColor}
          strokeWidth={stroke}
          strokeLinecap="round"
          strokeDasharray={circ}
          strokeDashoffset={dashOffset}
          transform={`rotate(-90 ${size / 2} ${size / 2})`}
        />
      </svg>
      <span
        className="breath-ring-label"
        style={{ color: darkSurface ? '#FFFFFF' : '#1E325C' }}
      >
        {label}
      </span>
    </div>
  );
};
