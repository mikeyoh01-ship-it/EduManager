"""Classify source rows and count exact master candidates. Never emit source values."""
from collections import Counter, defaultdict
import json
import re
import unicodedata
from xml.etree import ElementTree as ET


MAIN = "{http://schemas.openxmlformats.org/spreadsheetml/2006/main}"
HEADERS = {
    "기관": "org", "기관명": "org", "기관ID": "orgId",
    "강사": "teacher", "강사명": "teacher", "강사ID": "teacherId",
    "과정": "course", "과정명": "course", "교육명": "course",
    "과정코드": "code", "과정버전": "version", "버전": "version",
    "구분": "kind", "행구분": "kind", "교육구분": "kind",
    "메모": "memo", "비고": "memo", "지급대상": "payee",
}
TOTALS = {"합계", "소계", "총계", "총합계", "누계"}
CELL = re.compile(r"([A-Z]{1,3})([1-9][0-9]{0,6})")


def norm(text):
    if not isinstance(text, str):
        raise ValueError("expected string")
    return unicodedata.normalize("NFC", text.strip())


def required(value):
    result = norm(value)
    if not result:
        raise ValueError("missing key")
    return result


class Candidates:
    def __init__(self, rows, course=False):
        if not isinstance(rows, list) or not rows:
            raise ValueError("invalid master")
        self.names = defaultdict(set)
        self.ids = defaultdict(set)
        self.versions = defaultdict(set)
        seen = set()
        for row in rows:
            allowed = {"name", "aliases"} | ({"code", "version"} if course else {"id"})
            if not set(row) <= allowed or not isinstance(row.get("aliases", []), list):
                raise ValueError("invalid fields")
            identifier = required(row["code" if course else "id"])
            version = required(row["version"]) if course else ""
            identity = (identifier, version)
            if identity in seen:
                raise ValueError("duplicate master key")
            seen.add(identity)
            self.ids[identifier].add(identity)
            self.versions[version].add(identity)
            for name in [row["name"], *row.get("aliases", [])]:
                self.names[required(name)].add(identity)

    def match(self, name, identifier, version="", *, resolved=None):
        if not (name or identifier):
            return "MISSING"
        found = self.ids.get(identifier, set()) if identifier else self.names.get(name, set())
        if not found:
            return "UNMATCHED"
        if version:
            found = found & self.versions.get(version, set())
            if not found:
                return "VERSION_MISMATCH"
        if identifier and name:
            found = found & self.names.get(name, set())
            if not found:
                return "NAME_MISMATCH"
        if len(found) > 1:
            return "AMBIGUOUS"
        if resolved is not None:
            resolved.append(next(iter(found)))
        return None


def rich_text(node):
    # Exclude phonetic annotations from the visible name.
    runs = (run.findtext(MAIN + "t", "") for run in node.findall(MAIN + "r"))
    return norm(node.findtext(MAIN + "t", "") + "".join(runs))


def read_xml(z, part):
    if part.file_size > 16 * 1024 * 1024:
        raise ValueError("row review size limit")
    xml = z.read(part).decode("utf-8-sig")
    if "<!DOCTYPE" in xml or "\0" in xml:
        raise ValueError("unsupported XML")
    return ET.fromstring(xml)


def row_values(row, number, shared):
    values = {}
    for cell in row.findall(MAIN + "c"):
        ref = CELL.fullmatch(cell.attrib["r"])
        if not ref or int(ref[2]) != number or ref[1] in values:
            raise ValueError("invalid cell reference")
        kind = cell.get("t", "n")
        value = norm(cell.findtext(MAIN + "v", ""))
        if cell.find(MAIN + "f") is not None or kind in ("e", "b", "d"):
            value = None  # Do not trust cached formula results.
        elif kind == "s":
            if not value.isdecimal() or int(value) >= len(shared):
                raise ValueError("invalid string index")
            value = shared[int(value)]
        elif kind == "inlineStr":
            value = rich_text(cell.find(MAIN + "is"))
        values[ref[1]] = value
    return {column: value for column, value in values.items() if value != ""}


def classify(fields, first):
    marker = re.sub(r"\s+", "", fields.get("kind") or first or "")
    if marker in TOTALS:
        return "TOTAL"
    if marker in ("메모", "비고", "참고") or marker.startswith(("메모:", "비고:", "※")):
        return "MEMO"
    if "특강" in marker or "특강" in fields.get("course", ""):
        return "SPECIAL"
    return "DATA"


class RowReview:
    def __init__(self, data, report, issue, collect_row=None):
        masters = json.loads(data.decode("utf-8-sig"))
        if set(masters) != {"organizations", "instructors", "courses"}:
            raise ValueError("invalid master groups")
        self.org = Candidates(masters["organizations"])
        self.teacher = Candidates(masters["instructors"])
        self.course = Candidates(masters["courses"], course=True)
        self.add_issue = issue
        self.collect_row = collect_row
        self.reviewed = set()
        self.remaining = 100000
        self.counts = {"education": Counter(), "payments": Counter()}
        self.holds = {"education": 0, "payments": 0}
        self.locations = []
        self.sheet_rows = []
        report.update(scope="SOURCE_INVENTORY_AND_ROW_REVIEW", rowCounts=self.counts,
                      classifiedRows=self.locations, reviewRowCounts=self.holds, sheetRows=self.sheet_rows)

    def issue(self, code, **position):
        if "row" in position:
            location = (position.get("file"), position["sheet"], position["row"])
            if location not in self.reviewed:
                self.reviewed.add(location)
                self.holds["payments" if "file" in position else "education"] += 1
        self.add_issue(code, **position)

    def workbook(self, z, parts, sheets, file):
        shared = []
        if "xl/sharedstrings.xml" in parts:
            strings = read_xml(z, parts["xl/sharedstrings.xml"])
            shared = [rich_text(s) for s in strings.findall(MAIN + "si")]
        for index, part in enumerate(sheets, 1):
            position = {"sheet": index}
            if file:
                position["file"] = file
            self.sheet(read_xml(z, part), shared, position)

    def sheet(self, root, shared, position):
        payment = "file" in position
        group = "payments" if payment else "education"
        counts = Counter()
        remaining_before_sheet = self.remaining
        previous_holds = self.holds[group]
        candidates = 0
        boundaries = Counter()
        for merge in root.findall(MAIN + "mergeCells/" + MAIN + "mergeCell"):
            start, end = (int(CELL.fullmatch(ref)[2]) for ref in merge.attrib["ref"].split(":"))
            if end < start:
                raise ValueError("invalid range")
            boundaries[start] += 1
            boundaries[end + 1] -= 1
        changes = sorted(boundaries.items(), reverse=True)
        previous = merged = records = 0
        columns = {}
        labels_by_name = HEADERS
        if self.collect_row:
            amounts = {"원본실지급액": "amount", "실지급액": "net"} if payment else {"매출액": "amount"}
            labels_by_name = {**HEADERS, **amounts}
        for row in root.iterfind(MAIN + "sheetData/" + MAIN + "row"):
            number = int(row.attrib["r"])
            if number <= previous or number > 1048576:
                raise ValueError("invalid row")
            previous = number
            while changes and changes[-1][0] <= number:
                merged += changes.pop()[1]
            cells = row_values(row, number, shared)
            if not cells:
                continue
            self.remaining -= 1
            if self.remaining < 0:
                raise ValueError("row review limit")
            at = dict(position, row=number)
            header = {c: labels_by_name.get(re.sub(r"\s+", "", v)) for c, v in cells.items() if v}
            header = {c: field for c, field in header.items() if field}
            labels = set(header.values())
            if labels & {"org", "orgId"} and labels & {"course", "code", "teacher", "teacherId", "payee"}:
                if len(header) != len(labels):
                    counts["AMBIGUOUS_HEADER"] += 1
                    self.issue("AMBIGUOUS_HEADER", **at)
                    columns = {}
                    continue
                columns = header
                counts["HEADER"] += 1
                continue
            if not columns:
                counts["PREAMBLE"] += 1
                continue
            fields = {columns[c]: v for c, v in cells.items() if c in columns and v}
            first = cells[min(cells, key=lambda c: (len(c), c))]
            kind = "MEMO" if len(cells) == 1 and set(fields) == {"memo"} else classify(fields, first)
            counts[kind] += 1
            if kind != "DATA":
                self.locations.append(dict(at, kind=kind))
            if kind in ("TOTAL", "MEMO"):
                identities = fields.keys() & {"org", "teacher", "course", "payee"}
                if (fields.keys() & {"orgId", "teacherId", "code", "version"}
                        or len(identities) > 1 or (identities and "kind" in fields)
                        or any(v is None and c in columns for c, v in cells.items())):
                    self.issue("ROW_KIND_CONFLICT", **at)
                continue
            records += 1
            if kind == "SPECIAL":
                self.issue("SPECIAL_REVIEW", **at)
            if merged:
                self.issue("MERGED_ROW", **at)
            if any(v is None and c in columns for c, v in cells.items()):
                self.issue("UNVERIFIED_CELL", **at)
            matches = self.match(fields, payment, at)
            if (position.get("file"), position["sheet"], number) not in self.reviewed:
                candidates += 1
            if self.collect_row:
                amount = "net" if payment and "amount" not in columns.values() else "amount"
                self.collect_row(at, fields.get(amount), matches)
        if not columns:
            self.issue("HEADER_NOT_FOUND", **position)
        elif not records:
            self.issue("NO_DATA_ROWS", **position)
        total = remaining_before_sheet - self.remaining
        held = self.holds[group] - previous_holds
        if not columns:
            # No reliable header at the end: do not silently exclude unidentified rows.
            held, candidates = total, 0
        excluded = total - held - candidates
        if sum(counts.values()) != total or excluded < 0:
            raise ValueError("inconsistent sheet counts")
        self.counts[group].update(counts)
        self.sheet_rows.append(dict(position, counts=counts, total=total, candidates=candidates,
                                    excluded=excluded, held=held))

    def match(self, fields, payment, at):
        def record(prefix, reason):
            if reason:
                self.issue(prefix + "_" + reason, **at)

        matches = {"organization": [], "instructors": [], "course": []}
        record("ORG", self.org.match(fields.get("org"), fields.get("orgId"), resolved=matches["organization"]))
        teachers = re.split(r"[,;\n]", fields.get("teacher", ""))
        if len(teachers) > 1 and "teacherId" in fields:
            self.issue("INSTRUCTOR_ID_CONFLICT", **at)
        else:
            reasons = {self.teacher.match(norm(name), fields.get("teacherId"), resolved=matches["instructors"])
                       for name in teachers}
            for reason in sorted(reasons - {None}):
                record("INSTRUCTOR", reason)
        if not payment or fields.keys() & {"course", "code", "version"}:
            record("COURSE", self.course.match(fields.get("course"), fields.get("code"), fields.get("version"),
                                               resolved=matches["course"]))
        return matches
