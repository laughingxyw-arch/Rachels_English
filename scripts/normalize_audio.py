"""Normalize course audio loudness to a consistent EBU R128 speech target.

Applies one uniform linear gain (+ transparent -1.5 dBTP true-peak limiter) per
course across its continuous dialogue master and all practice/drill slices, so
short lessons and long TV sitcom lessons play at the same comfortable volume
while preserving natural intra-scene dialogue dynamics.
"""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import argparse
import hashlib
import json
import re
import shutil
import subprocess
import tempfile
import wave

ROOT = Path(__file__).resolve().parents[1]
SITE = ROOT / "site/dist"
COURSES_JS = SITE / "courses.js"
QUEUE_JSON = ROOT / "site/queue/courses.json"

TARGET_LUFS = -16.0
SKIP_TOLERANCE_LUFS = 0.7
CHECK_TOLERANCE_LUFS = 2.0
LIMITER_LINEAR = 0.8414  # -1.5 dBTP
MAX_GAIN_DB = 16.0
MIN_GAIN_DB = -12.0


def load_js(path: Path):
    return json.loads(path.read_text().split("=", 1)[1].strip().rstrip(";"))


def save_js(path: Path, var_name: str, payload, indent=None) -> None:
    path.write_text(f"window.{var_name} = " + json.dumps(payload, ensure_ascii=False, indent=indent) + ";\n")


def measure_ebur128(path: Path) -> tuple[float, float]:
    out = subprocess.run(
        ["ffmpeg", "-hide_banner", "-i", str(path), "-af", "ebur128=peak=true", "-f", "null", "-"],
        stderr=subprocess.PIPE,
        stdout=subprocess.DEVNULL,
        text=True,
        check=True,
    ).stderr
    summary = out.split("Summary:")[-1]
    i_match = re.search(r"I:\s*([-\d.]+)\s*LUFS", summary)
    p_match = re.search(r"Peak:\s*([-\d.]+)\s*dBFS", summary)
    if not i_match:
        raise RuntimeError(f"Could not measure EBU R128 loudness for {path}")
    lufs = float(i_match.group(1))
    peak = float(p_match.group(1)) if p_match else -99.0
    return lufs, peak


def media_duration(path: Path) -> float:
    if path.suffix.lower() == ".wav":
        with wave.open(str(path)) as w:
            return w.getnframes() / w.getframerate()
    out = subprocess.check_output(
        ["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "default=nw=1:nk=1", str(path)],
        text=True,
    )
    return float(out.strip())


def apply_gain(path: Path, gain_db: float) -> float:
    af = f"volume={gain_db:.2f}dB,alimiter=limit={LIMITER_LINEAR}:attack=5:release=50:level=false"
    suffix = path.suffix.lower()
    with tempfile.NamedTemporaryFile(dir=path.parent, suffix=suffix, delete=False) as tmp:
        tmp_path = Path(tmp.name)
    try:
        if suffix == ".wav":
            cmd = [
                "ffmpeg", "-v", "error", "-y", "-i", str(path),
                "-af", af, "-ar", "48000", "-ac", "2", "-c:a", "pcm_s16le",
                str(tmp_path),
            ]
        elif suffix == ".m4a":
            cmd = [
                "ffmpeg", "-v", "error", "-y", "-i", str(path),
                "-af", af, "-map_metadata", "-1", "-ar", "48000", "-ac", "2",
                "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart",
                str(tmp_path),
            ]
        else:
            raise ValueError(f"Unsupported audio format: {path}")
        subprocess.run(cmd, check=True)
        shutil.move(str(tmp_path), str(path))
    except Exception:
        tmp_path.unlink(missing_ok=True)
        raise
    return media_duration(path)


def normalize_course(course: dict, apply: bool) -> tuple[bool, float, float]:
    cid = course["id"]
    lesson_path = SITE / "lessons" / f"{cid}.js"
    lesson = load_js(lesson_path)
    cont = lesson.get("continuous")
    if not cont:
        raise RuntimeError(f"Course {cid} has no continuous audio")
    cont_path = SITE / cont["audioFile"]
    lufs, peak = measure_ebur128(cont_path)

    if not apply:
        return False, lufs, peak

    delta = TARGET_LUFS - lufs
    if abs(delta) <= SKIP_TOLERANCE_LUFS and peak <= -0.8:
        return False, lufs, peak

    gain_db = max(MIN_GAIN_DB, min(MAX_GAIN_DB, delta))

    rel_files = {cont["audioFile"]}
    for g in lesson["groups"]:
        rel_files.add(g["audioFile"])
    for b in lesson["drill"]:
        rel_files.add(b["audioFile"])

    def worker(rel: str) -> tuple[str, float]:
        return rel, apply_gain(SITE / rel, gain_db)

    with ThreadPoolExecutor(max_workers=4) as pool:
        durations = dict(pool.map(worker, sorted(rel_files)))

    # Update continuous metadata and final group end boundary cleanly.
    new_cd = durations[cont["audioFile"]]
    cont["duration"] = new_cd
    cont["sha256"] = hashlib.sha256(cont_path.read_bytes()).hexdigest()
    source_start = float(cont.get("sourceStart", 0.0))
    new_end = source_start + new_cd

    groups = lesson["groups"]
    for i, g in enumerate(groups):
        g["duration"] = durations[g["audioFile"]]
        if i == len(groups) - 1:
            g["end"] = new_end
            if g.get("phrases"):
                g["phrases"][-1]["end"] = new_end

    # Recalculate drill timeline smoothly with updated slice durations.
    cursor = 0.0
    for idx, block in enumerate(lesson["drill"]):
        pd = durations[block["audioFile"]]
        if idx > 0:
            cursor += 1.2
        block["duration_seconds"] = pd
        block["start_seconds"] = round(cursor, 5)
        plays = []
        repeats = int(block.get("repeats", len(block.get("plays", [])) or 3))
        for r in range(repeats):
            if r > 0:
                cursor += 0.7
            plays.append({"start_seconds": round(cursor, 5), "duration_seconds": pd})
            cursor += pd
        block["plays"] = plays
        block["end_seconds"] = round(cursor, 5)

    save_js(lesson_path, "LESSON", lesson)
    course["sourceSeconds"] = round(new_cd, 3) if cont_path.suffix == ".m4a" else new_cd
    course["drillSeconds"] = round(cursor, 3)

    after_lufs, after_peak = measure_ebur128(cont_path)
    print(f"NORMALIZED {cid:12} {lufs:6.1f} -> {after_lufs:6.1f} LUFS (gain {gain_db:+5.2f} dB, peak {after_peak:5.1f} dBFS, {len(rel_files)} files)")
    return True, after_lufs, after_peak


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apply", action="store_true", help="Normalize any courses outside target loudness.")
    parser.add_argument("--check", action="store_true", help="Fail if any live or queued course is outside target loudness.")
    args = parser.parse_args()

    live = load_js(COURSES_JS)
    queue = json.loads(QUEUE_JSON.read_text()) if QUEUE_JSON.is_file() else []

    live_changed = False
    queue_changed = False
    failures = []

    for tag, catalog in [("LIVE", live), ("QUEUE", queue)]:
        for c in catalog:
            changed, lufs, peak = normalize_course(c, apply=args.apply)
            if changed:
                if tag == "LIVE":
                    live_changed = True
                else:
                    queue_changed = True
            else:
                print(f"OK         {c['id']:12} {lufs:6.1f} LUFS (peak {peak:5.1f} dBFS)")
            if args.check:
                if abs(lufs - TARGET_LUFS) > CHECK_TOLERANCE_LUFS or peak > -0.3:
                    failures.append(f"{c['id']}: {lufs:.1f} LUFS, peak {peak:.1f} dBFS")

    if live_changed:
        save_js(COURSES_JS, "COURSES", live, indent=2)
    if queue_changed:
        QUEUE_JSON.write_text(json.dumps(queue, ensure_ascii=False, indent=2) + "\n")

    if failures:
        raise SystemExit("Loudness check failed:\n  " + "\n  ".join(failures))


if __name__ == "__main__":
    main()
