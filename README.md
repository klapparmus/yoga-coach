# Yoga Coach (Android)

An offline-first guided Android yoga practice app organized into five color-coded daily chapters (**Morning**, **Afternoon**, **Evening**, **Detox**, **Restore**) with real-time on-device visual pose-diff coaching and calm spoken voice cues.

## Key Features

- **5 Color-Coded Chapters & Curated Routines:**
  - **Morning** *(Warm Sand / Coral)* — *Sun Salutation A* (12 steps, 5 rounds, ~10 min)
  - **Afternoon** *(Sage / Forest Green)* — *Midday Pick-Me-Up* (8 steps, ~12 min)
  - **Evening** *(Slate Blue / Indigo)* — *Evening Unwind* (10 steps, ~18 min)
  - **Detox** *(Peach / Terracotta)* — *Detox & Twist Flow* (8 steps, ~14 min)
  - **Restore** *(Lavender / Plum)* — *Soulful Self-Care* (10 steps, ~15 min)
- **35-Pose Searchable Library:** English + Sanskrit pose titles, numbered step instructions, alignment tips, hold durations, and crisp minimalist deep-navy vector silhouettes.
- **Real-Time Visual Pose-Diff Overlay:** CameraX + bundled MediaPipe Pose Landmarker (`pose_landmarker_lite.task`) project a scaled dashed target outline anchored to your hips and torso length, color aligned segments emerald green and misaligned segments coral, and render up to 2 directional correction arrows with short labels legible from mat distance.
- **Calm Anti-Spam Voice Coaching & Breath Timer:** Priority-ranked spoken cues with hysteresis gating (80% / 68% for 1.2s), a 4.5-second cooldown, customizable breath pace (4s / 5s / 6s), optional *Wait Until Aligned* timer gate, automatic Left/Right transitions, floor-pose low-visibility grace, and automatic pause on interruptions.
- **100% Private & Offline by Construction:** Zero user accounts, local Room + DataStore streak/session history, full Audio + Silhouette fallback mode when camera is off or denied, and **zero `INTERNET` permission** in the merged APK manifest.

## Build & Verify Locally

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

The installable debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
