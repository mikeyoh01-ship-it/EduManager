"""Reconcile a protected, offline migration batch. No DB writes or user authentication."""
import argparse
from collections import defaultdict
from datetime import datetime, timezone
from hashlib import sha256
import json
import os
from pathlib import Path
import re
from uuid import UUID

from check_source_inventory import inspect, read_file, require, MIB
from source_rows import required


def digest(value):
    return sha256(json.dumps(value, sort_keys=True, separators=(",", ":")).encode()).hexdigest()


def unique_keys(pairs):
    result = dict(pairs)
    require(len(result) == len(pairs))
    return result


def load(path, limit=MIB):
    return json.loads(read_file(path, limit).decode("utf-8-sig"), object_pairs_hook=unique_keys)


def locator(at):
    return f"{at.get('file', 0)}:{at['sheet']}:{at['row']}"


def won(value):
    # Exact fixed-point arithmetic, including sub-won source discrepancies.
    if not isinstance(value, str) or not re.fullmatch(r"-?[0-9]{1,18}(?:\.[0-9]{1,18})?", value):
        return None
    whole, _, fraction = value.lstrip("-").partition(".")
    return (-1 if value.startswith("-") else 1) * int(whole + fraction.ljust(18, "0"))


def display(value):
    digits = str(abs(value)).zfill(19)
    return ("-" if value < 0 else "") + (digits[:-18] + "." + digits[-18:]).rstrip("0").rstrip(".")


def mapping(value):
    require(set(value) == {"organization", "instructors", "course"})
    require(isinstance(value["instructors"], list) and value["instructors"])
    teachers = sorted(required(t) for t in value["instructors"])
    require(len(teachers) == len(set(teachers)))
    course = value["course"]
    if course is not None:
        require(isinstance(course, list) and len(course) == 2)
        course = [required(k) for k in course]
    return {"organization": required(value["organization"]), "instructors": teachers, "course": course}


def collect(args):
    rows = {}

    def add(at, amount, matches):
        org, course = matches["organization"], matches["course"]
        rows[locator(at)] = {
            "amount": won(amount),
            "mapping": {"organization": org[0][0] if org else None,
                        "instructors": sorted({t[0] for t in matches["instructors"]}),
                        "course": list(course[0]) if course else None},
            "reasons": [],
        }

    inventory, status = inspect(args.education, args.payments, args.manifest, args.masters, add)
    if status == 2:
        return None, inventory["issues"][-1]["code"]
    blockers = []
    for item in inventory["issues"]:
        where = locator(item) if "row" in item else None
        if where in rows:
            rows[where]["reasons"].append(item["code"])
        else:
            blockers.append(item)
    for row in rows.values():
        if row["amount"] is None:
            row["reasons"].append("AMOUNT_MISSING_OR_INVALID")
        elif row["amount"] % (10 ** 18):
            row["reasons"].append("FRACTIONAL_AMOUNT")
    return (inventory["sha256"], rows, blockers), None


def reviewable(reasons):
    return bool(reasons) and all(code.startswith(("ORG_", "INSTRUCTOR_", "COURSE_"))
                                 or code == "SPECIAL_REVIEW" for code in reasons)


def validate_event(event, batch, rows, allowed, previous):
    require(set(event) == {"batch", "locator", "revision", "decision", "reviewerId", "evidenceId",
                           "mapping", "recordedAt"})
    require(datetime.fromisoformat(event["recordedAt"]).tzinfo is not None)
    location = event["locator"]
    require(event["batch"] == batch and location in rows)
    require(type(event["revision"]) is int and event["revision"] == len(previous) + 1)
    require(event["decision"] in ("APPROVE", "REJECT"))
    for field in ("reviewerId", "evidenceId"):
        require(str(UUID(event[field])) == event[field] and UUID(event[field]).int != 0)
    reasons = rows[location]["reasons"]
    require(reviewable(reasons))
    if event["decision"] == "REJECT":
        require(event["mapping"] is None)
        return
    selected = mapping(event["mapping"])
    original = rows[location]["mapping"]
    require(selected["organization"] in allowed["organizations"])
    require(set(selected["instructors"]) <= allowed["instructors"])
    require(set(original["instructors"]) <= set(selected["instructors"]))
    if selected["course"] is not None:
        require(tuple(selected["course"]) in allowed["courses"])
    for prefix, field in (("ORG_", "organization"), ("INSTRUCTOR_", "instructors"), ("COURSE_", "course")):
        if not any(reason.startswith(prefix) for reason in reasons):
            require(selected[field] == original[field])
        else:
            require(selected[field] is not None)


def review(args, batch, rows, source_hash):
    raw = read_file(args.masters, 8 * MIB)
    require(sha256(raw).hexdigest() == source_hash)
    masters = json.loads(raw.decode("utf-8-sig"), object_pairs_hook=unique_keys)
    allowed = {"organizations": {required(r["id"]) for r in masters["organizations"]},
               "instructors": {required(r["id"]) for r in masters["instructors"]},
               "courses": {(required(r["code"]), required(r["version"])) for r in masters["courses"]}}
    history = defaultdict(list)
    require(args.history.is_dir())
    for path in sorted(args.history.iterdir()):
        require(path.is_file() and not path.is_symlink() and path.suffix == ".json")
        event = load(path)
        location = event["locator"]
        validate_event(event, batch, rows, allowed, history[location])
        require(path.name == event_name(event))
        history[location].append(event)
    if args.record or getattr(args, "event", None) is not None:
        event = load(args.record) if args.record else args.event
        if getattr(args, "admin", False) and (event["batch"] != batch or event["locator"] not in rows
                or event["revision"] != len(history.get(event["locator"], [])) + 1):
            return None, None
        require("recordedAt" not in event)
        event["recordedAt"] = datetime.now(timezone.utc).isoformat()
        location = event["locator"]
        validate_event(event, batch, rows, allowed, history[location])
        try:
            with open(args.history / event_name(event), "x", encoding="utf8",
                      opener=lambda path, flags: os.open(path, flags, 0o600)) as output:
                json.dump(event, output, sort_keys=True)
        except FileExistsError:
            return None, None
        history[location].append(event)
    queue = []
    for location, row in rows.items():
        reasons = row["reasons"]
        if not reasons:
            continue
        events = history.get(location, [])
        decision = events[-1]["decision"] if events else "PENDING"
        if not reviewable(reasons):
            decision = "BLOCKED"
        if decision == "APPROVE":
            row["mapping"] = mapping(events[-1]["mapping"])
        item = dict(locator=location, reasons=reasons, decision=decision, revision=len(events))
        if getattr(args, "admin", False):
            item["mapping"] = row["mapping"]
            item["history"] = [{key: e[key] for key in ("decision", "revision", "recordedAt", "reviewerId",
                                                        "evidenceId", "mapping")} for e in events]
        queue.append(item)
    return queue, digest([batch, history])


def event_name(event):
    return event["locator"].replace(":", "-") + f"-{event['revision']:08d}.json"


def group_values(rows, label):
    return [row["amount"] for loc, row in rows.items() if loc.startswith("0:") == (label == "education")]


def totals(rows):
    result = {}
    for label in ("education", "payments"):
        values = group_values(rows, label)
        result[label] = dict(count=len(values), amount=None if None in values else display(sum(values)))
    return result


def compare(snapshot, review_hash, rows, report):
    require(set(snapshot) == {"reviewSha256", "rows"} and snapshot["reviewSha256"] == review_hash)
    require(isinstance(snapshot["rows"], list))
    after = {}
    for item in snapshot["rows"]:
        require(set(item) == {"locator", "amount", "mapping"})
        loc = item["locator"]
        require(re.fullmatch(r"(?:0|[1-9][0-9]*):[1-9][0-9]*:[1-9][0-9]*", loc) and loc not in after)
        amount = won(item["amount"])
        require(amount is not None)
        after[loc] = dict(amount=amount, mapping=mapping(item["mapping"]))
    report["after"] = totals(after)
    report["delta"] = {}
    for group in ("education", "payments"):
        before, current = report["before"][group], report["after"][group]
        amount_delta = sum(group_values(after, group)) - sum(group_values(rows, group))
        report["delta"][group] = dict(count=current["count"] - before["count"], amount=display(amount_delta))
    differences = []
    for loc in sorted(rows.keys() | after.keys()):
        if loc not in rows or loc not in after:
            differences.append(dict(locator=loc, code="EXTRA_ROW" if loc in after else "MISSING_ROW"))
        else:
            for key in ("amount", "mapping"):
                if rows[loc][key] != after[loc][key]:
                    differences.append(dict(locator=loc, code=key.upper() + "_MISMATCH"))
    report["differences"] = differences
    report["status"] = "DIFFERENCES" if differences else "MATCHED"


def run(args):
    stage = "SOURCE"
    try:
        result, error = collect(args)
        if error:
            return {"error": error}, 2
        hashes, rows, blockers = result
        batch = digest(["migration-review-v1", hashes, rows, blockers])
        report = dict(batch=batch, before=totals(rows), blockers=blockers, status="HOLD")
        stage = "REVIEW"
        queue, review_hash = review(args, batch, rows, hashes["masters"])
        if queue is None:
            return {"error": "STALE"}, 2
        report["queue"] = queue
        if blockers or not rows or any(q["decision"] != "APPROVE" for q in queue):
            return report, 1
        report.update(status="READY_FOR_COMPARISON", reviewSha256=review_hash)
        if args.after:
            stage = "AFTER"
            try:
                compare(load(args.after, 64 * MIB), review_hash, rows, report)
            except Exception:
                if not getattr(args, "admin", False):
                    raise
                report["status"] = "INVALID_AFTER"
                return report, 1
        return report, int(report["status"] == "DIFFERENCES")
    except Exception:
        return {"error": "INVALID_" + stage}, 2


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("education", "payments", "manifest", "masters", "history"):
        parser.add_argument(name, type=Path)
    action = parser.add_mutually_exclusive_group()
    action.add_argument("--record", type=Path, help="Register an externally authorized review decision")
    action.add_argument("--after", type=Path, help="Compare against a protected target export")
    result, status = run(parser.parse_args())
    print(json.dumps(result, indent=2))
    raise SystemExit(status)
