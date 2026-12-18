#!/usr/bin/env python3
"""
Deterministic single-source exporter: parses Android's YogaCatalog.kt into
web/src/data/yogaCatalog.json so the PWA shares 100% of the exact 35 poses,
17-landmark canonical skeletons, biomechanical JointAngleRules, and 5 routines.
"""
import json
import os
import re

ROOT = "/home/antigravity/klapparmus/yoga-coach"
KT_PATH = os.path.join(ROOT, "app/src/main/java/com/yogacoach/catalog/YogaCatalog.kt")
OUT_PATH = os.path.join(ROOT, "web/src/data/yogaCatalog.json")


def find_matching_paren(text: str, open_idx: int) -> int:
    depth = 0
    in_str = False
    esc = False
    for i in range(open_idx, len(text)):
        ch = text[i]
        if in_str:
            if esc:
                esc = False
            elif ch == "\\":
                esc = True
            elif ch == '"':
                in_str = False
        else:
            if ch == '"':
                in_str = True
            elif ch == "(":
                depth += 1
            elif ch == ")":
                depth -= 1
                if depth == 0:
                    return i
    raise ValueError(f"Unmatched '(' at index {open_idx}")


def extract_calls(text: str, name: str):
    results = []
    pattern = re.compile(rf"\b{name}\s*\(")
    pos = 0
    while True:
        m = pattern.search(text, pos)
        if not m:
            break
        open_idx = m.end() - 1
        close_idx = find_matching_paren(text, open_idx)
        results.append(text[open_idx + 1 : close_idx])
        pos = close_idx + 1
    return results


def get_str(block: str, field: str, default=None):
    m = re.search(rf"\b{field}\s*=\s*\"((?:[^\"\\]|\\.)*)\"", block)
    return m.group(1).replace('\\"', '"').replace("\\n", "\n") if m else default


def get_num(block: str, field: str, default=None):
    m = re.search(rf"\b{field}\s*=\s*(-?\d+(?:\.\d+)?)f?\b", block)
    if not m:
        return default
    raw = m.group(1)
    return float(raw) if "." in raw else int(raw)


def get_bool(block: str, field: str, default=False):
    m = re.search(rf"\b{field}\s*=\s*(true|false)\b", block)
    return (m.group(1) == "true") if m else default


def get_enum(block: str, field: str, enum_name: str, default=None):
    m = re.search(rf"\b{field}\s*=\s*{enum_name}\.([A-Z0-9_]+)", block)
    return m.group(1) if m else default


SKEL_KEYS = {
    "nose": "NOSE",
    "lShoulder": "LEFT_SHOULDER",
    "rShoulder": "RIGHT_SHOULDER",
    "lElbow": "LEFT_ELBOW",
    "rElbow": "RIGHT_ELBOW",
    "lWrist": "LEFT_WRIST",
    "rWrist": "RIGHT_WRIST",
    "lHip": "LEFT_HIP",
    "rHip": "RIGHT_HIP",
    "lKnee": "LEFT_KNEE",
    "rKnee": "RIGHT_KNEE",
    "lAnkle": "LEFT_ANKLE",
    "rAnkle": "RIGHT_ANKLE",
    "lHeel": "LEFT_HEEL",
    "rHeel": "RIGHT_HEEL",
    "lFoot": "LEFT_FOOT_INDEX",
    "rFoot": "RIGHT_FOOT_INDEX",
}


def parse_pose(block: str) -> dict:
    # Extract skeleton
    skel_calls = extract_calls(block, "normalizedSkeleton")
    assert len(skel_calls) == 1, f"Missing normalizedSkeleton in pose {get_str(block, 'id')}"
    skel = {}
    for kt_k, lm_k in SKEL_KEYS.items():
        m = re.search(
            rf"\b{kt_k}\s*=\s*p\(\s*(-?\d+(?:\.\d+)?)f?\s*,\s*(-?\d+(?:\.\d+)?)f?\s*\)",
            skel_calls[0],
        )
        assert m, f"Missing {kt_k} in pose {get_str(block, 'id')}"
        skel[lm_k] = {"x": float(m.group(1)), "y": float(m.group(2)), "visibility": 1.0}

    # Steps
    steps = []
    for sb in extract_calls(block, "PoseStepInstruction"):
        m = re.match(
            r'\s*(\d+)\s*,\s*"((?:[^"\\]|\\.)*)"\s*,\s*"((?:[^"\\]|\\.)*)"\s*',
            sb.strip(),
            re.DOTALL,
        )
        assert m, f"Could not parse PoseStepInstruction: {sb}"
        steps.append(
            {
                "stepNumber": int(m.group(1)),
                "instruction": m.group(2),
                "silhouettePoseKey": m.group(3),
            }
        )

    # Alignment tips
    tips_match = re.search(r"alignmentTips\s*=\s*listOf\s*\(", block)
    assert tips_match
    tips_end = find_matching_paren(block, tips_match.end() - 1)
    tips_body = block[tips_match.end() : tips_end]
    alignment_tips = re.findall(r'"((?:[^"\\]|\\.)*)"', tips_body)

    # Angle rules
    angle_rules = []
    for rb in extract_calls(block, "JointAngleRule"):
        angle_rules.append(
            {
                "id": get_str(rb, "id"),
                "jointA": get_enum(rb, "jointA", "LandmarkType"),
                "vertex": get_enum(rb, "vertex", "LandmarkType"),
                "jointB": get_enum(rb, "jointB", "LandmarkType"),
                "minDegrees": float(get_num(rb, "minDegrees", 0)),
                "maxDegrees": float(get_num(rb, "maxDegrees", 180)),
                "priority": int(get_num(rb, "priority", 2)),
                "tooSmallCue": get_str(rb, "tooSmallCue", ""),
                "tooLargeCue": get_str(rb, "tooLargeCue", ""),
                "tooSmallLabel": get_str(rb, "tooSmallLabel", ""),
                "tooLargeLabel": get_str(rb, "tooLargeLabel", ""),
                "arrowJoint": get_enum(rb, "arrowJoint", "LandmarkType"),
                "segmentStart": get_enum(rb, "segmentStart", "LandmarkType"),
                "segmentEnd": get_enum(rb, "segmentEnd", "LandmarkType"),
                "isSafetyCritical": get_bool(rb, "isSafetyCritical", False),
                "verticalReference": get_bool(rb, "verticalReference", False),
            }
        )

    return {
        "id": get_str(block, "id"),
        "englishName": get_str(block, "englishName"),
        "sanskritName": get_str(block, "sanskritName"),
        "chapter": get_enum(block, "chapter", "Chapter"),
        "defaultBreaths": int(get_num(block, "defaultBreaths", 5)),
        "holdDurationLabel": get_str(block, "holdDurationLabel", "5 breaths"),
        "isBilateral": get_bool(block, "isBilateral", False),
        "floorLowVisibility": get_bool(block, "floorLowVisibility", False),
        "steps": steps,
        "alignmentTips": alignment_tips,
        "canonicalSkeleton": skel,
        "angleRules": angle_rules,
    }


def parse_routine(block: str) -> dict:
    steps = []
    for sb in extract_calls(block, "RoutineStep"):
        pos_m = re.match(r'\s*(\d+)\s*,\s*"([^"]+)"', sb)
        assert pos_m, f"Bad RoutineStep: {sb}"
        hold_override = get_num(sb, "holdSecondsOverride", None)
        bilateral_m = re.search(r"\bbilateralOverride\s*=\s*(true|false)\b", sb)
        bilateral_override = (bilateral_m.group(1) == "true") if bilateral_m else None
        steps.append(
            {
                "stepNumber": int(pos_m.group(1)),
                "poseId": pos_m.group(2),
                "breaths": int(get_num(sb, "breaths", 5)),
                "holdSecondsOverride": int(hold_override) if hold_override is not None else None,
                "bilateralOverride": bilateral_override,
                "transitionCue": get_str(sb, "transitionCue", ""),
                "subRounds": int(get_num(sb, "subRounds", 1)),
            }
        )

    return {
        "id": get_str(block, "id"),
        "chapter": get_enum(block, "chapter", "Chapter"),
        "title": get_str(block, "title"),
        "subtitle": get_str(block, "subtitle"),
        "estimatedMinutes": int(get_num(block, "estimatedMinutes", 10)),
        "rounds": int(get_num(block, "rounds", 1)),
        "steps": steps,
    }


def main():
    src = open(KT_PATH, encoding="utf-8").read()
    poses = [parse_pose(b) for b in extract_calls(src, "YogaPose")]
    routines = [parse_routine(b) for b in extract_calls(src, "YogaRoutine")]

    assert len(poses) == 35, f"Expected 35 poses, got {len(poses)}"
    assert len(routines) == 5, f"Expected 5 routines, got {len(routines)}"
    pose_ids = {p["id"] for p in poses}
    for r in routines:
        for st in r["steps"]:
            assert st["poseId"] in pose_ids, f"Unknown pose {st['poseId']}"
    for p in poses:
        assert len(p["angleRules"]) >= 2, f"Pose {p['id']} has <2 angleRules"
        assert len(p["canonicalSkeleton"]) == 17, f"Pose {p['id']} has !=17 landmarks"

    os.makedirs(os.path.dirname(OUT_PATH), exist_ok=True)
    with open(OUT_PATH, "w", encoding="utf-8") as f:
        json.dump(
            {
                "poses": poses,
                "routines": routines,
                "sanskritSearchAliases": {
                    "three_legged_downward_dog": ["Tri Pada Adho Mukha Svanasana"]
                },
            },
            f,
            indent=2,
            ensure_ascii=False,
        )
    print(f"Exported {len(poses)} poses and {len(routines)} routines to {OUT_PATH}")


if __name__ == "__main__":
    main()
