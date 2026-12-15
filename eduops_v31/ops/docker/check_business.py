"""V51 business role checks for synthetic data only."""


def verify_business(client):
    key = "10000000-0000-4000-8000-00000000000"
    common = dict(organizationId=key+"1", businessYear=2026)
    first = {}
    for role in ("review", "admin", "staff", "finance", "viewer", "approver", "auditor"):
        request = client()
        request("/api/auth/login", {"loginId": role+"qa", "password": "review-only-qa"})
        operator = role in ("review", "admin", "staff")
        books = operator or role == "finance"
        financial = role in ("review", "admin", "finance")
        pay = role in ("review", "finance")
        payout = pay or role == "approver"
        contract = dict(common, serviceName="QA platform "+role)
        draft = dict(runId=key+"4", payeeId=key+"9", purpose="QA draft "+role)
        if role == "staff":
            request("/api/platform-contracts", dict(contract, finance={"revenue": "832492"}), expected=403)
            request("/api/instructor-payments", dict(draft, amounts={"baseFee": "832493"}), expected=403)
        if financial:
            contract["finance"] = {"revenue": "832492"}
        if pay:
            draft["amounts"] = {"baseFee": "832493"}
        order = dict(common, runId=key+"4", orderDate="2026-01-10", supplierId=key+"6",
                     items=[dict(bookId=key+"7", quantity=2, unitPrice="832491")])
        profile = dict(name="QA instructor "+role, skills=["QA skill"])
        cases = [
            ("book-orders", order, dict(status="DRAFT", orderDate="2026-01-11", note="QA edited"),
             books, books, books, "bookTitle", b"QA workbook", ("unitPrice", b"832491", financial)),
            ("instructors", profile, dict(active=True, profile=dict(profile, region="QA region")),
             operator, operator, operator, "name", b"QA instructor", None),
            ("platform-contracts", contract, dict(contract=dict(contract, scopeNote="QA edited")),
             operator, operator, books, "serviceName", b"QA platform", ("revenue", b"832492", financial)),
            ("instructor-payments", draft, dict(purpose="QA draft edited "+role),
             pay or role == "staff", pay, payout, "purpose", b"QA draft", ("baseFee", b"832493", payout)),
        ]
        for path, creation, edit, create_ok, edit_ok, download, field, marker, money in cases:
            endpoint = "/api/" + path
            created = request(endpoint, creation, expected=201 if create_ok else 403)
            if create_ok:
                first.setdefault(path, created["id"])
            target = created["id"] if create_ok else first[path]
            request(endpoint+"/"+target, dict(edit, version=0 if create_ok else 1),
                    method="PATCH", expected=204 if edit_ok else 403)
            csv = endpoint + "/export?columns="
            data = request(csv + field, file=True, expected=200 if download else 403)
            if download:
                assert marker in data and all(x not in data for x in (b"832491", b"832492", b"832493"))
            if money:
                column, amount, allowed = money
                data = request(csv + column, file=True, expected=200 if allowed else 403)
                if allowed:
                    assert amount in data, (role, path, column)
        request("/api/auth/logout", method="POST")
        print("Role", role, "business writes and exports passed", flush=True)
