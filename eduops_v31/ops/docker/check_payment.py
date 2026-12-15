"""Run against the private test stack only. No payment provider is involved."""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from threading import Barrier
from uuid import uuid4


def verify_payment(client):
    def login(role):
        request = client()
        request("/api/auth/login", {"loginId": role+"qa", "password": "review-only-qa"})
        return request

    staff, finance, approver = (login(role) for role in ("staff", "finance", "approver"))
    auditor = login("auditor")
    base = "/api/instructor-payments"
    draft = dict(runId="10000000-0000-4000-8000-000000000004",
                 payeeId="10000000-0000-4000-8000-000000000009", purpose="QA workflow")
    creation_key = uuid4()
    payment = staff(base, draft, expected=201, key=creation_key)
    assert staff(base, draft, expected=201, key=creation_key) == payment
    path = base + "/" + payment["id"]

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

    date = datetime.now(timezone(timedelta(hours=9))).date().isoformat()
    partial = dict(version=6, amount="50000", partial=True, paidDate=date,
                   transferRef="QA-FIRST", evidenceChecked=True)
    post(approver, "confirm-transfer", partial, 403)
    post(finance, "confirm-transfer", dict(partial, evidenceChecked=False), 400)
    race("finance", "confirm-transfer", partial, "PARTIAL", True)
    balance = dict(partial, version=7, amount="67000", partial=False, transferRef="QA-LAST")
    post(finance, "confirm-transfer", dict(balance, amount="67001"), 409)
    post(finance, "confirm-transfer", dict(balance, transferRef="QA-FIRST"), 409)
    race("finance", "confirm-transfer", balance, "PAID", False)
    auditor(path+"/transfers", expected=403)
    entries = finance(path+"/transfers")
    assert [x["amount"] for x in entries] == ["67000", "50000"]
    cancel = dict(version=8, paymentId=entries[0]["paymentId"], reason="DUPLICATE", evidenceChecked=True)
    post(approver, "reverse-transfer", cancel, 403)
    race("finance", "reverse-transfer", cancel, "PARTIAL", False)
    post(finance, "reverse-transfer", dict(cancel, version=9), 409)
    race("finance", "reverse-transfer", dict(cancel, version=9, paymentId=entries[1]["paymentId"]),
         "APPROVED", True)
    history = finance(path+"/transfers")
    assert len(history) == 2 and all(x["reversedDate"] and x["reason"] == "DUPLICATE" for x in history)
