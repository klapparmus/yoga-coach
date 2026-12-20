#!/usr/bin/env python3
"""
Generate warm, studio-mastered neural yoga voice cues (en-US-AvaNeural) for Yoga Coach PWA.

Reads web/src/data/yogaCatalog.json, synthesizes every spoken cue emitted by
PracticeSessionEngine via edge-tts, applies gentle studio warmth EQ + soft
loudness normalization (-18 LUFS) via ffmpeg, writes compact 24kHz mono MP3s to
web/public/audio/cues/, and generates web/src/audio/voiceManifest.ts.
"""

import asyncio
import hashlib
import json
import os
import subprocess
import tempfile
from pathlib import Path

import edge_tts

VOICE = "en-US-AvaNeural"
RATE = "-12%"
PITCH = "-2Hz"
CONCURRENCY = 8

VOICE_PREVIEW_CUE = (
    "Welcome to your practice. Take a slow, gentle breath in, and let your shoulders soften."
)
SWITCH_SIDES_CUE = "Gently switch sides... left side."
FINAL_BREATH_CUE = "One last slow, deep breath here."
COMPLETE_CUE = (
    "Practice complete... take a soft breath in, and carry this stillness with you."
)

ROOT = Path(__file__).resolve().parent.parent
CATALOG_PATH = ROOT / "src" / "data" / "yogaCatalog.json"
OUT_AUDIO_DIR = ROOT / "public" / "audio" / "cues"
MANIFEST_PATH = ROOT / "src" / "audio" / "voiceManifest.ts"

# Gentle warm studio EQ: subtle low warmth, smooth de-esser high roll-off,
# whisper-light room ambience, 120ms leading silence so Bluetooth never clips first syllable,
# consistent calm -18 LUFS loudness.
FFMPEG_AUDIO_FILTER = (
    "adelay=120|120,"
    "highpass=f=75,"
    "lowpass=f=7200,"
    "equalizer=f=220:t=q:w=1.0:g=2.0,"
    "equalizer=f=4500:t=q:w=1.2:g=-2.5,"
    "aecho=0.85:0.88:28:0.06,"
    "loudnorm=I=-18:TP=-2:LRA=9,"
    "afade=t=in:st=0:d=0.05"
)


def side_suffix(side: str) -> str:
    if side == "RIGHT":
        return ", right side"
    if side == "LEFT":
        return ", left side"
    return ""


def collect_all_cues(catalog: dict) -> list[str]:
    poses = {p["id"]: p for p in catalog["poses"]}
    cues: set[str] = {
        VOICE_PREVIEW_CUE,
        SWITCH_SIDES_CUE,
        FINAL_BREATH_CUE,
        COMPLETE_CUE,
    }

    for routine in catalog["routines"]:
        rounds = max(1, int(routine.get("rounds", 1)))
        for rnd in range(1, rounds + 1):
            for idx, st in enumerate(routine["steps"]):
                pose = poses[st["poseId"]]
                bilateral = (
                    st["bilateralOverride"]
                    if st.get("bilateralOverride") is not None
                    else bool(pose.get("isBilateral", False))
                )
                sides = ["RIGHT", "LEFT"] if bilateral else ["NONE"]
                breaths = max(1, int(st.get("breaths", 1)))
                trans = (st.get("transitionCue") or "").strip()

                for side in sides:
                    if rnd > 1 and idx == 0 and side in ("RIGHT", "NONE"):
                        cues.add(
                            f"Round {rnd} of {rounds}... {pose['englishName']}{side_suffix(side)}."
                        )
                    if rnd > 1 and breaths <= 1:
                        cues.add(f"{pose['englishName']}.")
                    if trans:
                        cues.add(f"{pose['englishName']}{side_suffix(side)}... {trans}")
                    else:
                        unit = "breath" if breaths == 1 else "breaths"
                        cues.add(
                            f"{pose['englishName']}{side_suffix(side)}... breathe steadily for {breaths} {unit}."
                        )

                tips = pose.get("alignmentTips") or []
                if tips and tips[0].strip():
                    cues.add(tips[0].strip())

    # Single-pose practice announcements from Pose Library
    for pose in catalog["poses"]:
        steps = pose.get("steps") or []
        first_instr = (
            steps[0]["instruction"].strip()
            if steps and steps[0].get("instruction")
            else f"Ease gently into {pose['englishName']}."
        )
        sides = ["RIGHT", "LEFT"] if pose.get("isBilateral") else ["NONE"]
        for side in sides:
            cues.add(f"{pose['englishName']}{side_suffix(side)}... {first_instr}")
        tips = pose.get("alignmentTips") or []
        if tips and tips[0].strip():
            cues.add(tips[0].strip())

    return sorted(cues)


def cue_hash(text: str) -> str:
    return hashlib.sha1(text.encode("utf-8")).hexdigest()[:12]


def to_natural_tts_text(text: str) -> str:
    # Replace ASCII ellipses with natural sentence breaks for smoother neural cadence
    return text.replace("... ", ". ").replace("...", ".")


async def synthesize_one(
    sem: asyncio.Semaphore, text: str, out_path: Path
) -> tuple[str, str]:
    key = cue_hash(text)
    rel_url = f"./audio/cues/{key}.mp3"
    if out_path.exists() and out_path.stat().st_size > 1000:
        return text, rel_url

    spoken = to_natural_tts_text(text)
    async with sem:
        for attempt in range(3):
            try:
                with tempfile.NamedTemporaryFile(suffix=".mp3", delete=False) as tmp:
                    raw_path = Path(tmp.name)
                try:
                    comm = edge_tts.Communicate(
                        spoken, voice=VOICE, rate=RATE, pitch=PITCH
                    )
                    await comm.save(str(raw_path))
                    proc = await asyncio.create_subprocess_exec(
                        "ffmpeg",
                        "-y",
                        "-loglevel",
                        "error",
                        "-i",
                        str(raw_path),
                        "-af",
                        FFMPEG_AUDIO_FILTER,
                        "-ar",
                        "24000",
                        "-ac",
                        "1",
                        "-b:a",
                        "32k",
                        str(out_path),
                    )
                    rc = await proc.wait()
                    if rc != 0:
                        raise RuntimeError(f"ffmpeg exited with {rc}")
                    return text, rel_url
                finally:
                    if raw_path.exists():
                        raw_path.unlink()
            except Exception:
                if attempt == 2:
                    raise
                await asyncio.sleep(0.8 * (attempt + 1))

    return text, rel_url


async def main() -> None:
    catalog = json.loads(CATALOG_PATH.read_text(encoding="utf-8"))
    cues = collect_all_cues(catalog)
    OUT_AUDIO_DIR.mkdir(parents=True, exist_ok=True)

    sem = asyncio.Semaphore(CONCURRENCY)
    tasks = [
        synthesize_one(sem, text, OUT_AUDIO_DIR / f"{cue_hash(text)}.mp3")
        for text in cues
    ]
    results = await asyncio.gather(*tasks)

    # Remove stale files not in manifest
    expected_files = {f"{cue_hash(t)}.mp3" for t in cues}
    for existing in OUT_AUDIO_DIR.glob("*.mp3"):
        if existing.name not in expected_files:
            existing.unlink()

    manifest = {text: url for text, url in sorted(results)}
    total_bytes = sum(p.stat().st_size for p in OUT_AUDIO_DIR.glob("*.mp3"))

    lines = [
        "// Auto-generated by scripts/generate-voice-cues.py — do not edit manually.",
        f"// Voice: {VOICE} (rate {RATE}, pitch {PITCH}, studio mastered -18 LUFS)",
        "",
        f"export const VOICE_PREVIEW_CUE = {json.dumps(VOICE_PREVIEW_CUE)};",
        "",
        "export const VOICE_CUE_MANIFEST: Record<string, string> = "
        + json.dumps(manifest, indent=2, ensure_ascii=False)
        + ";",
        "",
    ]
    MANIFEST_PATH.write_text("\n".join(lines), encoding="utf-8")
    print(
        f"Generated {len(manifest)} warm studio voice cues in {OUT_AUDIO_DIR} "
        f"({total_bytes / 1024 / 1024:.2f} MB total)."
    )


if __name__ == "__main__":
    asyncio.run(main())
