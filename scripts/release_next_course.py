"""Pop the next prepared course from the cellar queue into live courses.js."""
from pathlib import Path
import argparse
import datetime
import json

ROOT = Path(__file__).resolve().parents[1]
SITE = ROOT / "site/dist"
QUEUE_PATH = ROOT / "site/queue/courses.json"
COURSES_PATH = SITE / "courses.js"


def load_courses_js(path: Path) -> list[dict]:
    return json.loads(path.read_text().split("=", 1)[1].strip().rstrip(";"))


def save_courses_js(path: Path, courses: list[dict]) -> None:
    path.write_text("window.COURSES = " + json.dumps(courses, ensure_ascii=False, indent=2) + ";\n")


def validate_course_assets(course: dict) -> None:
    cid = course["id"]
    lesson_path = SITE / "lessons" / f"{cid}.js"
    assert lesson_path.is_file(), f"Missing lesson file: {lesson_path}"
    cover_path = SITE / course["cover"]
    assert cover_path.is_file(), f"Missing cover file: {cover_path}"
    lesson = json.loads(lesson_path.read_text().split("=", 1)[1].strip().rstrip(";"))
    files = {g["audioFile"] for g in lesson["groups"] + lesson["drill"]}
    if lesson.get("continuous"):
        files.add(lesson["continuous"]["audioFile"])
    for rel in sorted(files):
        assert (SITE / rel).is_file(), f"Missing audio file for {cid}: {rel}"


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dry-run", action="store_true", help="Print next course without modifying files.")
    parser.add_argument("--check-queue", action="store_true", help="Validate all queued courses without releasing.")
    parser.add_argument("--date", default=None, help="Override added date (YYYY-MM-DD).")
    args = parser.parse_args()

    if not QUEUE_PATH.is_file():
        print("RELEASED_ID=")
        print("REMAINING_COUNT=0")
        return

    queue = json.loads(QUEUE_PATH.read_text())
    if args.check_queue:
        live_ids = {c["id"] for c in load_courses_js(COURSES_PATH)}
        seen = set()
        for c in queue:
            cid = c["id"]
            assert cid not in seen, f"Duplicate queued course: {cid}"
            assert cid not in live_ids, f"Queued course already live: {cid}"
            validate_course_assets(c)
            seen.add(cid)
        print(f"Queue valid: {len(queue)} prepared courses ready ({', '.join(c['id'] for c in queue)})")
        return

    if not queue:
        print("RELEASED_ID=")
        print("REMAINING_COUNT=0")
        return

    next_course = dict(queue[0])
    validate_course_assets(next_course)
    today = args.date or datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=8))).strftime("%Y-%m-%d")
    next_course["added"] = today

    if args.dry_run:
        print(f"Would release: {next_course['id']} ({next_course['title']}) on {today}; {len(queue) - 1} remaining")
        return

    live = load_courses_js(COURSES_PATH)
    live = [next_course] + [c for c in live if c["id"] != next_course["id"]]
    save_courses_js(COURSES_PATH, live)
    remaining = queue[1:]
    QUEUE_PATH.write_text(json.dumps(remaining, ensure_ascii=False, indent=2) + "\n")

    print(f"RELEASED_ID={next_course['id']}")
    print(f"RELEASED_TITLE={next_course['title']}")
    print(f"REMAINING_COUNT={len(remaining)}")


if __name__ == "__main__":
    main()
