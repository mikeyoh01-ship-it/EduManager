"""Synthetic reconciliation fixtures. These are not production tax or rounding rules."""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from threading import Barrier
from uuid import uuid4


# mode, withholding base, income, local, supply, VAT, expenses, gross, net
EXAMPLES = (
    ("PERSON_33", 1000000, 30000, 3000, None, 0, 0, 1000000, 967000),
    ("PERSON_88", 1000000, 80000, 8000, None, 0, 0, 1000000, 912000),
    ("VAT_EXTRA", 0, 0, 0, 1000000, 100000, 0, 1100000, 1100000),
    ("VAT_INCLUDED", 0, 0, 0, 909091, 90909, 0, 1000000, 1000000),
    ("EXEMPT", 0, 0, 0, None, 0, 0, 1000000, 1000000),
    ("VAT_EXTRA", 0, 0, 0, 1000000, 100000, 15000, 1115000, 1115000),
    ("PERSON_33", 1000333, 30009, 3000, None, 0, 333, 1000333, 967324),
    ("PERSON_33", 1000334, 30010, 3001, None, 0, 334, 1000334, 967323),
    ("PERSON_33", 1000000, 30000, 3000, None, 0, 334, 1000334, 967334),
)


def concurrent_record(clients, path, body):
    gate = Barrier(2, timeout=10)
    filing = body["step"] == "FILE"
    keys = [uuid4(), uuid4()]
    if filing:
        keys[1] = keys[0]

    def submit(index):
        gate.wait()
        return clients[index](path, body, key=keys[index], expected=(200, 409))

    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(submit, (0, 1)))
    statuses = [s for s, _ in results]
    assert sorted(statuses) == ([200, 200] if filing else [200, 409]), statuses
    expected = dict(status="FILED" if filing else "PAID", version=body["version"])
    assert all(result == expected for status, result in results if status == 200)
    key = keys[statuses.index(200)]
    assert clients[0](path, body, key=key) == expected
    clients[0](path, dict(body, version=0), key=key, expected=409, error_code="IDEMPOTENCY_KEY_REUSED")
    clients[0](path, body, key=uuid4(), expected=409, error_code="INSTRUCTOR_TAX_CONFLICT")
    return dict(action="tax-remittance", key=str(key), body=body, result=expected)


def verify_restored_tax(client, snapshot):
    assert len(snapshot) == len(EXAMPLES) == len({row[0] for row in snapshot})
    finance = client()
    finance("/api/auth/login", dict(loginId="financeqa", password="review-only-qa"))
    statuses = {1: "PAID", 2: "REVIEW_REQUIRED", 3: "UNAVAILABLE", 7: "PENDING"}
    for i, (path, result) in enumerate(snapshot, 1):
        if i in statuses:
            assert finance(path + "/tax-remittance")["status"] == statuses[i], i
            finance(path + "/review-result", expected=409)
        else:
            assert finance(path + "/review-result")["result"] == result, i
    print("Restored payment reviews and remittance states matched.")
    verify_restored_draft(client, finance)


def verify_restored_draft(client, finance):
    staff, other = client(), client()
    staff("/api/auth/login", dict(loginId="staffqa", password="review-only-qa"))
    other("/api/auth/login", dict(loginId="financeqa", password="review-only-qa"))
    base = "/api/instructor-payments"
    draft = dict(runId="10000000-0000-4000-8000-000000000004",
                 payeeId="10000000-0000-4000-8000-000000000009", purpose="QA-Restore")
    key = uuid4()
    created = staff(base, draft, expected=201, key=key)
    assert staff(base, draft, expected=201, key=key) == created
    path = base + "/" + created["id"]
    gate = Barrier(2, timeout=10)

    def edit(send, fee):
        body = dict(version=0, purpose="QA-Restore-Edited", amounts=dict(baseFee=fee))
        gate.wait()
        return send(path, body, method="PATCH", expected=(204, 409))

    fees = [120000, 130000]
    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(edit, (finance, other), fees))
    assert sorted(status for status, _ in results) == [204, 409]
    assert next(body for status, body in results if status == 409)["code"] == "INSTRUCTOR_PAYMENT_STALE"
    winner = fees[results.index((204, None))]
    page = finance(base + "?keyword=QA-Restore")
    assert page["totalCount"] == len(page["rows"]) == 1
    row = page["rows"][0]
    assert row["id"] == created["id"] and row["purpose"] == "QA-Restore-Edited"
    assert row["version"] == 1 and row["status"] == "DRAFT" and row["baseFee"] == str(winner)
    print("Restored draft creation, replay, concurrent edit and readback passed.")
    verify_restored_approval(client, staff, finance, path, winner)


def verify_restored_approval(client, staff, finance, path, fee):
    approvers = [client(), client()]
    for send in approvers:
        send("/api/auth/login", dict(loginId="approverqa", password="review-only-qa"))
    approve = path + "/approve"
    assert staff(path + "/submit", dict(version=1), key=uuid4()) == dict(status="SUBMITTED", version=2)
    assert finance(path + "/review", dict(version=2), key=uuid4()) == dict(status="REVIEWED", version=3)
    approvers[0](approve, dict(version=3), key=uuid4(), expected=409,
                 error_code="INSTRUCTOR_PAYMENT_TAX_NOT_VERIFIED")
    # Synthetic fixture-v27 amounts only.
    tax = dict(version=3, taxMode="PERSON_33", taxRuleVersion="fixture-v27", evidenceRef="qa-restore",
               withholdingBase=fee, grossAmount=fee, incomeTax=2000, localTax=1000, netExpected=fee-3000)
    finance(path + "/review-result", tax, method="PATCH", expected=204)
    approvers[0](approve, dict(version=4), key=uuid4(), expected=409,
                 error_code="INSTRUCTOR_PAYMENT_ACCOUNT_REQUIRED")
    account = dict(version=4, accountVersionId="20000000-0000-4000-8000-000000000001")
    finance(path + "/account-version", account, method="PATCH", expected=204)
    staff(approve, dict(version=5), key=uuid4(), expected=403, error_code="INSTRUCTOR_PAYMENT_SELF_APPROVAL")
    finance(approve, dict(version=5), key=uuid4(), expected=403)
    gate = Barrier(2, timeout=10)
    key = uuid4()

    def submit_approval(send):
        gate.wait()
        return send(approve, dict(version=5), key=key)

    with ThreadPoolExecutor(max_workers=2) as pool:
        assert list(pool.map(submit_approval, approvers)) == [dict(status="APPROVED", version=6)] * 2
    approvers[0](approve, dict(version=6), key=key, expected=409, error_code="IDEMPOTENCY_KEY_REUSED")
    print("Restored submission, review, approval guards and concurrent approval passed.")


def verify_tax(client):
    def login(role):
        send = client()
        send("/api/auth/login", dict(loginId=role+"qa", password="review-only-qa"))
        return send

    staff, finance, approver, auditor = map(login, ("staff", "finance", "approver", "auditor"))
    clients = [finance, login("finance")]
    today = datetime.now(timezone(timedelta(hours=9))).date()
    base = "/api/instructor-payments"
    snapshot = []
    for i, (mode, taxable, income, local, supply, vat, expenses, gross, net) in enumerate(EXAMPLES, 1):
        draft = dict(runId="10000000-0000-4000-8000-000000000004",
                     payeeId="10000000-0000-4000-8000-000000000009", purpose=f"QA tax {i}")
        path = base + "/" + staff(base, draft, expected=201)["id"]
        amounts = dict(baseFee=900000, materialFee=70000, otherAmount=30000, reimbursedAmount=expenses)
        finance(path, dict(version=0, purpose=draft["purpose"], amounts=amounts), method="PATCH", expected=204)
        staff(path+"/submit", dict(version=1), key=uuid4())
        finance(path+"/review", dict(version=2), key=uuid4())
        review = path+"/review-result"
        data = dict(version=3, taxMode=mode, evidenceRef=f"qa-tax-{i}", taxRuleVersion="fixture-v27",
                    withholdingBase=taxable, incomeTax=income, localTax=local, supplyAmount=supply,
                    vatAmount=vat, grossAmount=gross, netExpected=net)
        for delta in (-1, 1):
            finance(review, dict(data, netExpected=net+delta), method="PATCH", expected=422,
                    error_code="INSTRUCTOR_PAYMENT_TAX_TOTAL_MISMATCH")
        extra = max(1, vat)
        finance(review, dict(data, grossAmount=gross+extra, netExpected=net+extra), method="PATCH",
                expected=422, error_code="INSTRUCTOR_PAYMENT_GROSS_MISMATCH")
        if i == 1:
            approver(review, data, method="PATCH", expected=403)
            finance(review, dict(data, taxRuleVersion="unapproved"), method="PATCH", expected=422,
                    error_code="INSTRUCTOR_PAYMENT_TAX_RULE_NOT_APPROVED")
            finance(review, dict(data, localTax="3000.1"), method="PATCH", expected=400)
        if mode.startswith("VAT_"):
            finance(review, dict(data, supplyAmount=None), method="PATCH", expected=422,
                    error_code="INSTRUCTOR_PAYMENT_VAT_INCOMPLETE")
        if mode == "EXEMPT":
            finance(review, dict(data, vatAmount=1), method="PATCH", expected=422)
        finance(review, data, method="PATCH", expected=204)
        saved = finance(review)
        snapshot.append((path, saved["result"]))
        assert saved["version"] == 4
        for name, value in data.items():
            if name != "version":
                assert saved["result"].get(name) == (None if value is None else str(value)), (i, name)
        print("Tax review verified", i, mode, flush=True)
        if i not in (1, 2, 3, 7):
            continue
        finance(path+"/account-version", dict(version=4, accountVersionId="20000000-0000-4000-8000-000000000001"),
                method="PATCH", expected=204)
        approver(path+"/approve", dict(version=5), key=uuid4())
        record = path+"/tax-remittance"
        filing = dict(version=6, step="FILE", taxMonth=today.isoformat()[:7], date=today.isoformat(),
                      evidenceChecked=True)
        finance(record, filing, key=uuid4(), expected=409)
        transfer = dict(version=6, amount=net, paidDate=today.isoformat(), transferRef=f"QA-TAX-{i}", evidenceChecked=True)
        finance(path+"/confirm-transfer", transfer, key=uuid4())
        filing["version"] = 7
        if not income:
            assert finance(record)["status"] == "UNAVAILABLE"
            finance(record, filing, key=uuid4(), expected=409, error_code="INSTRUCTOR_TAX_UNVERIFIED")
            continue
        assert finance(record)["status"] == "PENDING"
        if i == 7:
            continue
        payment = dict(filing, step="PAY")
        auditor(record, expected=403)
        approver(record, filing, key=uuid4(), expected=403)
        finance(record, payment, key=uuid4(), expected=409)
        finance(record, dict(filing, evidenceChecked=False), key=uuid4(), expected=400)
        finance(record, dict(filing, date=(today+timedelta(days=1)).isoformat()), key=uuid4(), expected=409)
        concurrent_record(clients, record, filing)
        assert finance(record)["status"] == "FILED"
        finance(record, dict(payment, taxMonth="2000-01"), key=uuid4(), expected=409)
        concurrent_record(clients, record, payment)
        result = approver(record)
        assert result["status"] == "PAID" and result["filedDate"] == result["paidDate"] == today.isoformat()
        assert (result["incomeTax"], result["localTax"]) == (str(income), str(local))
        if i == 2:
            reversal = dict(version=7, paymentId=finance(path+"/transfers")[0]["paymentId"],
                            reason="RETURNED", evidenceChecked=True)
            finance(path+"/reverse-transfer", reversal, key=uuid4())
            assert finance(record)["status"] == "REVIEW_REQUIRED"
            finance(record, dict(payment, version=8), key=uuid4(), expected=409)
        print("Tax remittance and concurrency verified", i, flush=True)
    return snapshot
