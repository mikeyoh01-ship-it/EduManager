"""Verify the synthetic scheduler fixture through the internal Apache API."""
import json


def verify_renewals(client, stage, root):
    handover = stage == "handover"
    keys = {("QA D60", 60), ("QA D30", 60), ("QA D30", 30),
            ("QA D07", 60), ("QA D07", 30), ("QA D07", 7)}
    moved = {("QA D07", 30), ("QA D07", 7)} if handover else set()
    completed = ("QA D07", 60)
    identities = root / "renewal-ids.json"
    sessions, assigned = {}, {}
    for role, expected in (("viewer", set()), ("finance", moved), ("staff", keys - moved)):
        request = client()
        sessions[role] = request
        request("/api/auth/login", {"loginId": role + "qa", "password": "review-only-qa"})
        for mine in (False, True):
            page = request("/api/tasks?mine=" + str(mine).lower())
            wanted = expected if mine or role == "viewer" else keys
            rows = {(r["subject"], r["renewalLeadDays"]): r for r in page["rows"]}
            assert page["totalCount"] == len(page["rows"]) == len(wanted) and set(rows) == wanted
            for key, row in rows.items():
                assert row["taskType"] == "PLATFORM_RENEWAL_NOTICE"
                assert row["owner"] == ("FINANCE Fixture" if key in moved else "STAFF Fixture")
                assert row["status"] == ("COMPLETED" if handover and key == completed else "PLANNED")
        assigned[role] = rows
        print(stage, role, len(expected), "assigned notices", flush=True)

    all_rows = sessions["staff"]("/api/tasks")["rows"]
    snapshot = sorted([r["subject"], r["renewalLeadDays"], r["id"], r["dueDate"]] for r in all_rows)
    assert len(snapshot) == len({item[2] for item in snapshot}) == 6
    if handover:
        assert snapshot == json.loads(identities.read_text())
        return
    identities.write_text(json.dumps(snapshot))
    task = assigned["staff"][completed]
    path = "/api/tasks/" + task["id"]
    change = {"version": task["version"], "status": "COMPLETED"}
    sessions["viewer"](path, change, method="PATCH", expected=403)
    sessions["staff"](path, change, method="PATCH", expected=204)
    sessions["staff"](path, change, method="PATCH", expected=409)
