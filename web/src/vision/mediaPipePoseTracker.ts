import { FilesetResolver, PoseLandmarker } from '@mediapipe/tasks-vision';
import type { LandmarkMap, LandmarkType, PoseFrame } from '../engine/types';
import { ALL_LANDMARKS, LANDMARK_MEDIAPIPE_INDEX } from '../engine/types';

/**
 * 100% on-device MediaPipe Pose Landmarker running in-browser via WebGL/WASM.
 * Loads both WASM runtime and pose_landmarker_lite.task from local PWA assets
 * so zero video frames or tracking requests ever leave the user's device.
 */
export class OnDevicePoseTracker {
  private landmarker: PoseLandmarker | null = null;
  private initPromise: Promise<PoseLandmarker> | null = null;
  private lastVideoTime = -1;

  async init(): Promise<PoseLandmarker> {
    if (this.landmarker) return this.landmarker;
    if (this.initPromise) return this.initPromise;

    this.initPromise = (async () => {
      const base = import.meta.env.BASE_URL || '/';
      const wasmPath = `${base}mediapipe/wasm`;
      const modelPath = `${base}mediapipe/pose_landmarker_lite.task`;

      const vision = await FilesetResolver.forVisionTasks(wasmPath);

      try {
        this.landmarker = await PoseLandmarker.createFromOptions(vision, {
          baseOptions: {
            modelAssetPath: modelPath,
            delegate: 'GPU',
          },
          runningMode: 'VIDEO',
          numPoses: 1,
          minPoseDetectionConfidence: 0.45,
          minPosePresenceConfidence: 0.45,
          minTrackingConfidence: 0.45,
        });
      } catch {
        // Fallback smoothly to CPU delegate if WebGL unavailable
        this.landmarker = await PoseLandmarker.createFromOptions(vision, {
          baseOptions: {
            modelAssetPath: modelPath,
            delegate: 'CPU',
          },
          runningMode: 'VIDEO',
          numPoses: 1,
          minPoseDetectionConfidence: 0.45,
          minPosePresenceConfidence: 0.45,
          minTrackingConfidence: 0.45,
        });
      }

      return this.landmarker;
    })();

    return this.initPromise;
  }

  detectFrame(video: HTMLVideoElement, nowMs: number, isMirrored: boolean): PoseFrame | null {
    if (!this.landmarker || video.readyState < 2 || video.videoWidth === 0) {
      return null;
    }
    if (video.currentTime === this.lastVideoTime) {
      return null;
    }
    this.lastVideoTime = video.currentTime;

    const result = this.landmarker.detectForVideo(video, nowMs);
    const raw = result.landmarks?.[0];
    if (!raw || raw.length === 0) {
      return { timestampMs: nowMs, landmarks: {}, isMirrored };
    }

    const landmarks: LandmarkMap = {};
    for (const key of ALL_LANDMARKS as LandmarkType[]) {
      const idx = LANDMARK_MEDIAPIPE_INDEX[key];
      const pt = raw[idx];
      if (!pt) continue;
      landmarks[key] = {
        x: pt.x,
        y: pt.y,
        visibility: pt.visibility ?? 0.9,
      };
    }

    return {
      timestampMs: nowMs,
      landmarks,
      isMirrored,
    };
  }

  close(): void {
    if (this.landmarker) {
      this.landmarker.close();
      this.landmarker = null;
    }
    this.initPromise = null;
    this.lastVideoTime = -1;
  }
}
