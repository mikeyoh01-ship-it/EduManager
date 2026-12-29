"""Run against the private test stack only. No payment provider is involved."""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from threading import Barrier
from uuid import uuid4


def verify_payment(client, *, restored=False):
    def login(role):
        request = client()
        request("/api/auth/login", {"loginId": role+"qa", "password": "review-only-qa"})
        return request

    finance, approver = login("finance"), login("approver")
    auditor = login("auditor")
    base = "/api/instructor-payments"

    if restored:
        page = finance(base + "?keyword=QA-Restore")
        assert page["totalCount"] == len(page["rows"]) == 1
        row = page["rows"][0]
        assert row["purpose"] == "QA-Restore-Edited" and row["status"] == "APPROVED" and row["version"] == 6
        assert row["netExpected"] in ("117000", "127000")
        path, net = base + "/" + row["id"], int(row["netExpected"])
    else:
        path = create_approved_payment(login("staff"), finance, approver, login, base)
        net = 117000
    post, race = payment_requests(login, path)
    remaining = net - 50000
    date = datetime.now(timezone(timedelta(hours=9))).date().isoformat()
    partial = dict(version=6, amount="50000", partial=True, paidDate=date,
                   transferRef="QA-FIRST", evidenceChecked=True)
    post(approver, "confirm-transfer", partial, 403)
    post(finance, "confirm-transfer", dict(partial, evidenceChecked=False), 400)
    retries = [race("finance", "confirm-transfer", partial, "PARTIAL", True)]
    if restored:
        record = path + "/tax-remittance"
        filing = dict(version=8, step="FILE", taxMonth=date[:7], date=date, evidenceChecked=True)
        assert finance(record)["status"] == "UNAVAILABLE"
        finance(record, dict(filing, version=7), key=uuid4(), expected=409, error_code="INSTRUCTOR_PAYMENT_STALE")
    balance = dict(partial, version=7, amount=str(remaining), partial=False, transferRef="QA-LAST")
    post(finance, "confirm-transfer", dict(balance, amount=str(remaining + 1)), 409)
    post(finance, "confirm-transfer", dict(balance, transferRef="QA-FIRST"), 409)
    retries.append(race("finance", "confirm-transfer", balance, "PAID", False))
    if restored:
        from check_tax import concurrent_record
        clients = [finance, login("finance")]
        assert finance(record)["status"] == "PENDING"
        retries.append(concurrent_record(clients, record, filing))
        assert finance(record)["status"] == "FILED"
        retries.append(concurrent_record(clients, record, dict(filing, step="PAY")))
        paid = finance(record)
        assert paid == dict(status="PAID", version=8, taxMonth=date[:7], filedDate=date, paidDate=date,
                            incomeTax="2000", localTax="1000")
    auditor(path+"/transfers", expected=403)
    entries = finance(path+"/transfers")
    assert [x["amount"] for x in entries] == [str(remaining), "50000"]
    cancel = dict(version=8, paymentId=entries[0]["paymentId"], reason="DUPLICATE", evidenceChecked=True)
    post(approver, "reverse-transfer", cancel, 403)
    retries.append(race("finance", "reverse-transfer", cancel, "PARTIAL", False))
    if restored:
        check_remittance_review(finance, record, filing, paid, 9)
    post(finance, "reverse-transfer", dict(cancel, version=9), 409)
    last_cancel = dict(cancel, version=9, paymentId=entries[1]["paymentId"])
    retries.append(race("finance", "reverse-transfer", last_cancel, "APPROVED", True))
    history = finance(path+"/transfers")
    assert len(history) == 2 and all(x["reversedDate"] and x["reason"] == "DUPLICATE" for x in history)
    if restored:
        check_remittance_review(finance, record, filing, paid, 10)
        print("Restored filing, tax payment and review after both reversals passed.")
        return dict(id=row["id"], net=row["netExpected"], history=history, retries=retries,
                    remittance=dict(paid, version=10, status="REVIEW_REQUIRED"))


def verify_recovered_payment(client, snapshot):
    finance = client()
    finance("/api/auth/login", dict(loginId="financeqa", password="review-only-qa"))
    base = "/api/instructor-payments"
    page = finance(base + "?keyword=QA-Restore")
    assert page["totalCount"] == len(page["rows"]) == 1
    row = page["rows"][0]
    assert row["id"] == snapshot["id"] and row["netExpected"] == snapshot["net"]
    assert row["status"] == "APPROVED" and row["version"] == 10 and row.get("actualPaid") is None
    path = base + "/" + row["id"]
    retries = snapshot["retries"]
    assert [r["action"] for r in retries] == ["confirm-transfer"] * 2 + ["tax-remittance"] * 2 + ["reverse-transfer"] * 2
    assert len({r["key"] for r in retries}) == 6
    for retry in retries:
        endpoint = path + "/" + retry["action"]
        body = retry["body"]
        result = finance(endpoint, body, key=retry["key"])
        assert result == retry["result"], retry["action"]
        finance(endpoint, dict(body, version=body["version"] + 1), key=retry["key"],
                expected=409, error_code="IDEMPOTENCY_KEY_REUSED")
    assert finance(path + "/transfers") == snapshot["history"]
    assert finance(path + "/tax-remittance") == snapshot["remittance"]
    print("Restored payment history, six retries and six key conflicts passed.")


def verify_followup_payment(client, previous=None):
    """Submit on the promoted timeline, then retry only after its recovery."""
    staff, finance = client(), client()
    staff("/api/auth/login", dict(loginId="staffqa", password="review-only-qa"))
    finance("/api/auth/login", dict(loginId="financeqa", password="review-only-qa"))
    base = "/api/instructor-payments"
    purpose = "QA-Followup"
    if previous is None:
        assert finance(base + "?keyword=" + purpose)["totalCount"] == 0
        draft = dict(runId="10000000-0000-4000-8000-000000000004",
                     payeeId="10000000-0000-4000-8000-000000000009", purpose=purpose)
        created = staff(base, draft, expected=201, key=uuid4())
        previous = dict(id=created["id"], key=str(uuid4()))
        edit = dict(version=0, purpose=purpose, amounts=dict(baseFee=140000))
        finance(base + "/" + created["id"], edit, method="PATCH", expected=204)
    path = base + "/" + previous["id"] + "/submit"
    result = staff(path, dict(version=1), key=previous["key"])
    assert result == dict(status="SUBMITTED", version=2)
    page = finance(base + "?keyword=" + purpose)
    assert page["totalCount"] == len(page["rows"]) == 1
    row = page["rows"][0]
    assert row["id"] == previous["id"] and row["baseFee"] == "140000"
    assert row["status"] == "SUBMITTED" and row["version"] == 2
    return previous


def check_remittance_review(finance, record, filing, paid, version):
    assert finance(record) == dict(paid, version=version, status="REVIEW_REQUIRED")
    for step in ("FILE", "PAY"):
        finance(record, dict(filing, step=step, version=version), key=uuid4(), expected=409,
                error_code="INSTRUCTOR_PAYMENT_STALE")


def payment_requests(login, path):
    def post(actor, action, body, status, code=None, key=None):
        return actor(path+"/"+action, body, expected=status, key=key or uuid4(), error_code=code)

    def race(role, action, body, state, same_key):
        clients = [login(role), login(role)]
        gate = Barrier(2, timeout=10)
        keys = [uuid4(), uuid4()]
        if same_key:
            keys[1] = keys[0]

        def send(index):
            gate.wait()
            return post(clients[index], action, body, (200, 409), key=keys[index])

        with ThreadPoolExecutor(max_workers=2) as pool:
            results = list(pool.map(send, range(2)))
        statuses = [status for status, _ in results]
        assert sorted(statuses) == ([200, 200] if same_key else [200, 409]), (action, statuses)
        expected = dict(status=state, version=body["version"]+1)
        for status, result in results:
            if status == 200:
                assert result == expected, (action, result)
        winner = keys[statuses.index(200)]
        assert post(clients[0], action, body, 200, key=winner) == expected
        post(clients[0], action, dict(body, version=body["version"]+1), 409,
             "IDEMPOTENCY_KEY_REUSED", winner)
        post(clients[1], action, body, 409)
        print("Payment", action, state, statuses, "replay and conflict checks passed", flush=True)
        return dict(action=action, key=str(winner), body=body, result=expected)

    return post, race


def create_approved_payment(staff, finance, approver, login, base):
    draft = dict(runId="10000000-0000-4000-8000-000000000004",
                 payeeId="10000000-0000-4000-8000-000000000009", purpose="QA workflow")
    creation_key = uuid4()
    payment = staff(base, draft, expected=201, key=creation_key)
    assert staff(base, draft, expected=201, key=creation_key) == payment
    path = base + "/" + payment["id"]

    post, race = payment_requests(login, path)
    edit = dict(version=0, purpose=draft["purpose"], amounts={"baseFee": "120000"})
    finance(path, edit, method="PATCH", expected=204)
    post(finance, "submit", dict(version=1), 403, "INSTRUCTOR_PAYMENT_REQUESTER_REQUIRED")
    race("staff", "submit", dict(version=1), "SUBMITTED", True)
    post(approver, "approve", dict(version=2), 409)
    post(staff, "review", dict(version=2), 403)
    race("finance", "review", dict(version=2), "REVIEWED", False)
    post(approver, "approve", dict(version=3), 409, "INSTRUCTOR_PAYMENT_TAX_NOT_VERIFIED")
    tax = dict(version=3, taxMode="PERSON_33", taxRuleVersion="fixture-v27", evidenceRef="qa-only",
               withholdingBase="120000", grossAmount="120000", incomeTax="2000", localTax="1000",
               netExpected="117000")
    finance(path+"/review-result", tax, method="PATCH", expected=204)
    post(approver, "approve", dict(version=4), 409, "INSTRUCTOR_PAYMENT_ACCOUNT_REQUIRED")
    account = dict(version=4, accountVersionId="20000000-0000-4000-8000-000000000001")
    approver(path+"/account-version", account, method="PATCH", expected=403)
    finance(path+"/account-version", account, method="PATCH", expected=204)
    post(staff, "approve", dict(version=5), 403, "INSTRUCTOR_PAYMENT_SELF_APPROVAL")
    post(finance, "approve", dict(version=5), 403)
    race("approver", "approve", dict(version=5), "APPROVED", True)
    return path
