"""Read-only inventory of the education workbook and instructor payment archive."""
import argparse
from collections import Counter
from hashlib import sha256
from io import BytesIO
import json
from pathlib import Path
import re
import unicodedata
from xml.etree import ElementTree as ET
from xml.parsers import expat
from zipfile import ZipFile
from source_rows import RowReview

SHEETS, PAYMENTS = 13, 26
MIB = 1024 * 1024
MAIN = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"
REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
PACKAGE = "{http://schemas.openxmlformats.org/package/2006/relationships}"
CONTENT = "{http://schemas.openxmlformats.org/package/2006/content-types}"
XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml."
ROUND = re.compile(r"(?<![0-9])(?:제\s*)?([0-9]{1,5})\s*차(?!량)")


def require(ok):
    if not ok:
        raise ValueError("invalid inventory input")


def key(value):
    require(isinstance(value, str) and value.strip())
    return unicodedata.normalize("NFC", value.strip()).casefold()


def path_key(value):
    name = key(value)
    require("\\" not in name and ":" not in name and "\0" not in name)
    require(all(part not in ("", ".", "..") for part in name.split("/")))
    return name


def read_file(path, limit):
    with path.open("rb") as stream:
        require(0 < path.stat().st_size <= limit)
        data = stream.read(limit + 1)
        require(0 < len(data) <= limit)
        return data


def members(z, max_bytes):
    info = z.infolist()
    require(0 < len(info) <= 2048 and sum(i.file_size for i in info) <= max_bytes)
    for entry in info:
        require(not entry.flag_bits & 1 and entry.orig_filename == entry.filename)
        name = path_key(entry.filename.removesuffix("/"))
        if not entry.is_dir():
            yield name, entry


def metadata(z, part, tag):
    require(part.file_size <= 2 * MIB)
    xml = z.read(part).decode("utf-8-sig")
    require("<!DOCTYPE" not in xml and "\0" not in xml)
    root = ET.fromstring(xml)
    require(root.tag == tag)
    return root


def check_worksheet(z, part):
    # Parse without retaining cells, processing formulas or resolving external entities.
    parser = expat.ParserCreate(namespace_separator="}")

    def first_element(name, attrs):
        require("{" + name == MAIN + "worksheet")
        parser.StartElementHandler = None

    parser.StartElementHandler = first_element
    parser.StartDoctypeDeclHandler = lambda *_: require(False)
    with z.open(part) as stream:
        parser.ParseFile(stream)


def workbook(data, budget, review=None, file=None):
    with ZipFile(BytesIO(data)) as z:
        parts = {}
        for name, entry in members(z, 128 * MIB):
            require(name not in parts)
            budget[0] -= entry.file_size
            require(budget[0] >= 0)
            parts[name] = entry
        types = metadata(z, parts["[content_types].xml"], CONTENT + "Types")
        overrides = {path_key(node.attrib["PartName"].removeprefix("/")): node.attrib["ContentType"]
                     for node in types.findall(CONTENT + "Override")}
        require(overrides.get("xl/workbook.xml") == XLSX + "sheet.main+xml")
        book = metadata(z, parts["xl/workbook.xml"], MAIN + "workbook")
        links = metadata(z, parts["xl/_rels/workbook.xml.rels"], PACKAGE + "Relationships")
        targets = {}
        for link in links.findall(PACKAGE + "Relationship"):
            rid = link.attrib["Id"]
            require(rid not in targets)
            if link.get("Type") == REL + "/worksheet":
                require(link.get("TargetMode", "Internal") == "Internal")
                target = link.attrib["Target"]
                targets[rid] = path_key(target[1:] if target.startswith("/") else "xl/" + target)
            else:
                targets[rid] = None
        names, ids, used, sheets = [], set(), set(), []
        for sheet in book.findall(MAIN + "sheets/" + MAIN + "sheet"):
            sid = int(sheet.attrib["sheetId"])
            part = targets[sheet.attrib["{" + REL + "}id"]]
            require(sid > 0 and sid not in ids and part in parts and part not in used)
            require(overrides.get(part) == XLSX + "worksheet+xml")
            ids.add(sid)
            used.add(part)
            names.append(key(sheet.attrib["name"]))
            check_worksheet(z, parts[part])
            sheets.append(parts[part])
        require(names)
        if review:
            review.workbook(z, parts, sheets, file)
        # Repacking or renaming an XLSX must not hide a byte-identical set of parts.
        fingerprint = sha256()
        for name in sorted(parts):
            fingerprint.update(sha256(name.encode()).digest())
            with z.open(parts[name]) as stream:
                part_hash = sha256()
                while chunk := stream.read(65536):
                    part_hash.update(chunk)
                fingerprint.update(part_hash.digest())
        return names, fingerprint.digest()


def manifest(data):
    plan = json.loads(data.decode("utf-8-sig"))
    require(set(plan) == {"sheets", "payments"})
    require(isinstance(plan["sheets"], list) and isinstance(plan["payments"], list))
    sheets = [key(s) for s in plan["sheets"]]
    require(len(sheets) == len(set(sheets)) == SHEETS and len(plan["payments"]) == PAYMENTS)
    files = {}
    for row in plan["payments"]:
        require(set(row) == {"path", "group", "round"})
        name, number = path_key(row["path"]), row["round"]
        require(name.endswith(".xlsx") and name not in files)
        require(type(number) is int and 1 <= number <= 99999)
        files[name] = (key(row["group"]), number)
    return sheets, files


def inspect(education, payments, reference=None, masters=None, collect_row=None):
    report = {"scope": "SOURCE_INVENTORY_ONLY", "sha256": {}, "issues": []}

    def issue(code, **positions):
        report["issues"].append(dict(code=code, **positions))

    def read(label, path, limit):
        data = read_file(path, limit)
        report["sha256"][label] = sha256(data).hexdigest()
        return data

    stage = "MANIFEST"
    try:
        expected, files = [], {}
        if reference:
            expected, files = manifest(read("manifest", reference, MIB))
            declared = {}
            for i, batch in enumerate(files.values(), 1):
                if batch in declared:
                    issue("DUPLICATE_MANIFEST_ROUND", expectedFile=i, firstExpectedFile=declared[batch])
                declared.setdefault(batch, i)
        else:
            issue("MANIFEST_REQUIRED")
        stage = "MASTERS"
        review = RowReview(read("masters", masters, 8 * MIB), report, issue, collect_row) if masters else None
        stage = "EDUCATION"
        budget = [512 * MIB]
        names, _ = workbook(read("education", education, 64 * MIB), budget, review)
        report["sheetCount"] = len(names)
        if len(names) != SHEETS:
            issue("SHEET_COUNT")
        counts = Counter(names)
        for i, name in enumerate(names, 1):
            if counts[name] > 1:
                issue("DUPLICATE_SHEET", sheet=i)
            if expected and name not in expected:
                issue("UNEXPECTED_SHEET", sheet=i)
            elif expected and expected.index(name) != i - 1:
                issue("SHEET_POSITION", sheet=i, expectedSheet=expected.index(name) + 1)
        for i, name in enumerate(expected, 1):
            if not counts[name]:
                issue("MISSING_SHEET", expectedSheet=i)

        stage = "PAYMENTS"
        paths, digests, rounds = {}, {}, {}
        expected_positions = {name: i for i, name in enumerate(files, 1)}
        report["paymentFiles"] = []
        count = 0
        with ZipFile(BytesIO(read("payments", payments, 256 * MIB)), metadata_encoding="cp949") as z:
            for index, (name, entry) in enumerate(members(z, 256 * MIB), 1):
                if not name.endswith(".xlsx") or name.split("/")[-1].startswith("~$"):
                    issue("UNEXPECTED_MEMBER", member=index)
                    continue
                count += 1
                require(entry.file_size <= 64 * MIB)
                blob = z.read(entry)
                tabs, digest = workbook(blob, budget, review, count)
                report["paymentFiles"].append(dict(file=count, expectedFile=expected_positions.get(name),
                                                   sha256=sha256(blob).hexdigest(), sheetCount=len(tabs)))
                if digest in digests:
                    issue("DUPLICATE_CONTENT", file=count, firstFile=digests[digest])
                else:
                    digests[digest] = count
                    if len(set(tabs)) != len(tabs):
                        issue("DUPLICATE_PAYMENT_SHEET", file=count)
                if name in paths:
                    issue("DUPLICATE_FILE", file=count, firstFile=paths[name])
                paths.setdefault(name, count)
                folder, _, base = name.rpartition("/")
                numbers = [int(n) for n in ROUND.findall(base)]
                if len(numbers) > 1 or 0 in numbers:
                    issue("AMBIGUOUS_ROUND", file=count)
                    continue
                if name in files:
                    group, number = files[name]
                    if numbers and numbers[0] != number:
                        issue("ROUND_MISMATCH", file=count)
                        number = numbers[0]
                else:
                    if files:
                        issue("UNEXPECTED_FILE", file=count)
                        continue
                    if not numbers:
                        issue("ROUND_UNKNOWN", file=count)
                        continue
                    group, number = folder, numbers[0]
                if (group, number) in rounds:
                    issue("DUPLICATE_ROUND", file=count, firstFile=rounds[group, number])
                rounds.setdefault((group, number), count)
        report.update(paymentCount=count, distinctRounds=len(rounds))
        if count != PAYMENTS:
            issue("PAYMENT_COUNT")
        if not files:
            previous = {}
            for group, number in sorted(rounds):
                if group in previous and number > previous[group] + 1:
                    issue("POSSIBLE_ROUND_GAP", afterFile=rounds[group, previous[group]],
                          beforeFile=rounds[group, number])
                previous[group] = number
        for i, (name, batch) in enumerate(files.items(), 1):
            if name not in paths:
                issue("MISSING_FILE", expectedFile=i)
            if batch not in rounds:
                issue("MISSING_ROUND", expectedFile=i)
    except Exception:
        # Parser errors and filesystem exceptions may contain original paths or cell text.
        issue("INVALID_" + stage)
        return report, 2
    return report, int(bool(report["issues"]))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("education", type=Path)
    parser.add_argument("payments", type=Path)
    parser.add_argument("--manifest", type=Path)
    parser.add_argument("--masters", type=Path, help="Review row types and exact master candidates")
    args = parser.parse_args()
    result, status = inspect(args.education, args.payments, args.manifest, args.masters)
    print(json.dumps(result, indent=2))
    raise SystemExit(status)
