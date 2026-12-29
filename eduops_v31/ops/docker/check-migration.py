"""Synthetic checks for verify-images.ps1's private Docker network only."""
import io
import json
import os
from http.client import HTTPConnection
from http.cookies import SimpleCookie
from pathlib import Path
import shutil
import sys
import uuid
from zipfile import ZipFile

root = Path("/batch")


def prepare():
    sys.path.insert(0, "/tests")
    from test_review_batch import BatchTest
    case = BatchTest()
    case.setUp()
    try:
        for source, name in [("education", "education.xlsx"), ("payments", "payments.zip"),
                             ("manifest", "inventory.json"), ("masters", "masters.json")]:
            shutil.copyfile(case.root / source, root / name)
        (root / "target.json").write_text(json.dumps(case.after))
        os.chown(root / "history", 10001, 10001)
        (root / "history").chmod(0o700)
    finally:
        case.doCleanups()


def client():
    cookies = SimpleCookie()
    endpoint = "/api/admin/migration-review"

    def request(path=endpoint, data=None, expected=200, csrf=True, method=None, file=False,
                key=None, error_code=None):
        headers = {}
        method = method or ("GET" if data is None else "POST")
        if method != "GET":
            if csrf:
                token = request("/api/auth/csrf")
                headers[token["headerName"]] = cookies["XSRF-TOKEN"].value
            headers["Content-Type"] = "application/json"
            if key is not None:
                headers["Idempotency-Key"] = str(key)
            elif method == "POST" and path in ("/api/course-runs", "/api/book-orders", "/api/instructors",
                                             "/api/platform-contracts", "/api/instructor-payments"):
                headers["Idempotency-Key"] = str(uuid.uuid4())
        # The isolated Apache listener uses HTTP. Keep secure session cookies in memory.
        headers["Cookie"] = "; ".join(f"{k}={v.value}" for k, v in cookies.items())
        conn = HTTPConnection("web", 8080, timeout=95)
        try:
            conn.request(method, path,
                         None if data is None else json.dumps(data), headers)
            response = conn.getresponse()
            for value in response.headers.get_all("Set-Cookie", []):
                cookies.load(value)
            body = response.read()
            if isinstance(expected, tuple):
                assert response.status in expected, (method, path, response.status, expected)
                return response.status, None if response.status == 204 else json.loads(body)
            assert response.status == expected, (method, path, response.status, expected, body[:100] if response.status >= 400 else '')
            if error_code is not None:
                assert json.loads(body)["code"] == error_code, (path, json.loads(body)["code"], error_code)
            if expected == 403:
                assert json.loads(body)["code"] and not response.getheader("Content-Disposition")
                assert b"732491" not in body and b"QA baseline" not in body
                return
            if file:
                assert "attachment" in response.getheader("Content-Disposition", "")
                return body
            if expected == 200 and path == endpoint:
                assert "no-store" in response.getheader("Cache-Control", "")
                assert b"PRIVATE" not in body
            return json.loads(body) if expected in (200, 201) and body else None
        finally:
            conn.close()

    return request


def check_writes(extra_grant):
    runs = "/api/course-runs"
    prefix = "10000000-0000-4000-8000-00000000000"
    baseline = runs + "/" + prefix + "4"
    original = baseline + "/sessions"
    details = dict(organizationId=prefix+"1", businessYear=2026, seasonCode="WINTER")
    session = dict(startAt="2026-01-13T09:00:00+09:00", endAt="2026-01-13T10:00:00+09:00", title="QA new")
    roles = ["viewer"] if extra_grant else ["viewer", "auditor", "approver", "finance", "staff", "admin", "review"]
    for role in roles:
        request = client()
        request("/api/auth/login", {"loginId": role + "qa", "password": "review-only-qa"})
        for kind in ("EDUCATION", "BOOKS", "INSTRUCTORS", "PLATFORM", "PAYMENTS", "COURSES"):
            content = request(f"/api/admin/excel-import/{kind}/template",
                              expected=200 if role == "review" else 403, file=True)
            if content:
                with ZipFile(io.BytesIO(content)) as workbook:
                    assert "xl/workbook.xml" in workbook.namelist() and workbook.testzip() is None
        if extra_grant:
            print("All six XLSX templates blocked for non-super admin with extra grants")
            return
        allowed = role in ("review", "admin", "staff")
        for column, granted in [("courseName", allowed or role == "finance"),
                                ("revenue", role in ("review", "admin", "finance"))]:
            data = request(runs + "/export?columns=" + column, expected=200 if granted else 403, file=True)
            if granted:
                assert (b"QA baseline" if column == "courseName" else b"732491") in data
                if column == "courseName":
                    assert b"732491" not in data
        created = request(runs, dict(details, courseId=prefix+"2", revisionId=prefix+"3"),
                          expected=201 if allowed else 403)
        run = runs + "/" + created["id"] if allowed else baseline
        status = 200 if allowed else 403
        updated = request(run, dict(details, version=0, scheduleStatus="UNCONFIRMED", headcount=17),
                          method="PUT", expected=status)
        sessions = run + "/sessions"
        added = request(sessions, session, expected=status)
        item = sessions + "/" + (added["id"] if allowed else prefix+"5")
        changed = request(item, dict(session, version=0, title="QA updated"), method="PUT", expected=status)
        if allowed:
            assert updated["headcount"] == 17 and updated["version"] == 1
            assert changed["version"] == 1 and request(sessions)[0]["title"] == "QA updated"
        request(item + ("?version=1" if allowed else "?version=0"), method="DELETE", expected=status)
        if allowed:
            assert request(sessions) == []
        assert [row["title"] for row in request(original)] == ["QA session"]
        request("/api/auth/logout", method="POST")
        print("Role", role, "writes, CSV and XLSX passed", flush=True)


def verify():
    request = client()
    request(expected=401)
    request("/api/auth/login", {"loginId": "reviewqa", "password": "review-only-qa"})
    initial = request()
    event = dict(batch=initial["batch"], locator="1:1:2", revision=1, decision="REJECT",
                 evidenceId=str(uuid.uuid4()), mapping=None)
    request(data=event, expected=403, csrf=False)
    assert request(data=event)["queue"][0]["decision"] == "REJECT"
    request(data=event, expected=409)
    rows = json.loads((root / "target.json").read_text())
    event.update(revision=2, decision="APPROVE", evidenceId=str(uuid.uuid4()), mapping=rows[13]["mapping"])
    approved = request(data=event)
    assert approved["status"] == "READY_FOR_COMPARISON"
    assert [e["decision"] for e in request()["queue"][0]["history"]] == ["REJECT", "APPROVE"]
    after = root / "after.json"
    for status in ("MATCHED", "DIFFERENCES"):
        after.write_text(json.dumps(dict(reviewSha256=approved["reviewSha256"], rows=rows)))
        result = request()
        assert result["status"] == status
        if status == "DIFFERENCES":
            assert result["delta"]["payments"] == {"count": -1, "amount": "-26"}
        rows.pop()
    after.write_text("{}")
    assert request()["status"] == "INVALID_AFTER"


def export_fixture(stage):
    import subprocess
    report = json.loads(subprocess.check_output(
        [sys.executable, "-I", "-B", "/opt/eduops/migration/admin_review.py", str(root)],
        input=b""))
    rows = json.loads((root / "target.json").read_text())
    assert [e["decision"] for e in report["queue"][0]["history"]] == ["REJECT", "APPROVE"]
    if stage == "missing":
        rows.pop()
    snapshot = {"reviewSha256": report["reviewSha256"], "rows": rows}
    (root / "after.json").write_text(json.dumps({} if stage == "invalid" else snapshot))


if __name__ == "__main__":
    stage = sys.argv[1]
    if stage == "restored":
        from urllib.parse import quote
        request = client()
        request("/api/auth/login", {"loginId": "reviewqa", "password": "review-only-qa"})
        def page(number, keyword=""):
            return request(f"/api/organizations?page={number}&size=20&sort=name%2Casc&keyword={quote(keyword)}")
        pages = [page(1), page(2), page(1, "가온")]
        names = [r["name"] for p in pages[:2] for r in p["rows"]]
        if len(set(names)) != 27 or [p["totalCount"] for p in pages] != [27, 27, 4]:
            raise ValueError("Unexpected restored page counts")
        if [n for n in names if not n.startswith("기관")] != ["가온교육","서울연수원","가온-교육","a교육","가온A","가온b","B교육"]:
            raise ValueError("Unexpected restored order")
        print(json.dumps(pages, ensure_ascii=True))
    elif stage in ("renewal", "handover"):
        from check_renewals import verify_renewals
        verify_renewals(client, stage, root)
    elif stage == "tax":
        from check_tax import verify_tax
        (root / "tax-reviews.json").write_text(json.dumps(verify_tax(client)))
    elif stage == "restored-tax":
        from check_tax import verify_restored_tax
        verify_restored_tax(client, json.loads((root / "tax-reviews.json").read_text()))
    elif stage in ("payment", "restored-transfers"):
        from check_payment import verify_payment
        snapshot = verify_payment(client, restored=stage == "restored-transfers")
        if stage == "restored-transfers":
            (root / "payment-history.json").write_text(json.dumps(snapshot))
    elif stage in ("recovered-payment", "promoted-payment", "recovered-followup"):
        from check_payment import verify_recovered_payment, verify_followup_payment
        verify_recovered_payment(client, json.loads((root / "payment-history.json").read_text()))
        followup = root / "followup-payment.json"
        if stage == "promoted-payment":
            followup.write_text(json.dumps(verify_followup_payment(client)))
        elif stage == "recovered-followup":
            verify_followup_payment(client, json.loads(followup.read_text()))
    elif stage == "business":
        from check_business import verify_business
        verify_business(client)
    elif stage in ("matched", "missing", "invalid"):
        export_fixture(stage)
    elif stage in ("writes", "grants"):
        check_writes(stage == "grants")
    else:
        {"prepare": prepare, "verify": verify}[stage]()
