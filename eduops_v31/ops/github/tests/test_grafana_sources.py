from pathlib import Path
import json
import runpy
import subprocess
import sys
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[2] / "docker/check-grafana-sources.py"
check = runpy.run_path(str(SCRIPT))["check"]
SOURCES = [{"uid": "p", "name": "Metrics", "type": "prometheus"}]


class GrafanaSources(unittest.TestCase):
    def test_same_uid_cannot_resolve_across_organizations(self):
        sources = [dict(SOURCES[0], orgId=1)]
        rule = {"orgID": 1, "data": [{"datasourceUid": "p"}]}
        group = {"orgId": 1, "rules": [rule]}
        export = {"apiVersion": 1, "groups": [group]}
        self.assertEqual(check(sources, [], export), [])
        group["orgId"] = 2
        for dashboards, alerts in [([], export), ([], [dict(rule, orgID=2)]),
                                   ([{"meta": {"orgId": 2}, "dashboard": {"panels": []}}], [])]:
            self.assertTrue(check(sources, dashboards, alerts))
        with self.assertRaises(ValueError):
            check([dict(SOURCES[0], orgId=True)], [], [])

    def test_grouped_alerts_include_later_groups_and_keep_indices(self):
        rules = {"apiVersion": 1, "groups": [
            {"rules": [{"data": [{"datasourceUid": "p"}]}]},
            {"rules": [{"data": [{"datasourceUid": "missing"}]}]},
        ]}
        errors = check(SOURCES, [], rules)
        self.assertEqual(errors, ["alert[1]: unsupported or unresolved datasourceUid"])
        for invalid in ({"groups": []}, {"apiVersion": 1, "groups": [{}]},
                        {"apiVersion": 1, "groups": [], "rules": [{}]}):
            with self.assertRaises(ValueError):
                check(SOURCES, [], invalid)

    def test_implicit_variable_and_annotation_sources_need_review(self):
        for section, item in (("templating", {"type": "query"}),
                              ("annotations", {"type": "tags"})):
            model = {"panels": [], section: {"list": [item]}}
            self.assertTrue(check(SOURCES, [model], []))
            item["datasource"] = {"type": "prometheus", "uid": "p"}
            self.assertEqual(check(SOURCES, [model], []), [])
        model = {"panels": [], "templating": {"list": [{"type": "constant"}]}}
        self.assertEqual(check(SOURCES, [model], []), [])

    def test_cli_status_and_redaction(self):
        with tempfile.TemporaryDirectory() as folder:
            sources, rules, dashboard = (Path(folder) / name for name in ("sources", "rules", "dashboard"))
            sources.write_text(json.dumps(SOURCES), encoding="utf-8-sig")
            rules.write_text("[]", encoding="utf8")
            for status, data in [(0, '{"panels":[]}'),
                                 (2, '{"panels":[{"datasource":"private","datasource":"Metrics"}]}'),
                                 (1, '{"panels":[{"datasource":"private"}]}'),
                                 (2, 'private')]:
                dashboard.write_text(data, encoding="utf8")
                result = subprocess.run([sys.executable, "-B", SCRIPT, "--sources", sources,
                                         "--alerts", rules, dashboard], capture_output=True)
                self.assertEqual(result.returncode, status)
                self.assertNotIn(b"private", result.stdout + result.stderr)
            dashboard.write_text('{"orgId":1,"panels":[]}', encoding="utf8")
            rule = {"data": [{"datasourceUid": "p"}]}
            rules.write_text(json.dumps({"apiVersion": 1, "groups": [
                {"orgId": 98765, "rules": [rule, rule]}]}), encoding="utf8")
            result = subprocess.run([sys.executable, "-B", SCRIPT, "--sources", sources,
                                     "--alerts", rules, dashboard], capture_output=True)
            self.assertEqual(result.returncode, 1)
            self.assertIn(b"alerts: 2", result.stdout)
            self.assertNotIn(b"98765", result.stdout + result.stderr)

    def test_prometheus_with_legacy_name_and_alert_expression(self):
        dashboard = {"dashboard": {"panels": [
            {"datasource": "Metrics", "targets": [{"expr": "up"}]},
            {"targets": [{"datasource": {"uid": "p", "type": "prometheus"}}]},
        ]}}
        alerts = [{"data": [{"datasourceUid": "p"}, {"datasourceUid": "__expr__"}]}]
        self.assertEqual(check(SOURCES, [dashboard], alerts), [])

    def test_missing_dynamic_and_conflicting_references(self):
        for ref in (None, "$source", "p", {"uid": "missing"}, {"type": "loki", "uid": "p"}):
            with self.subTest(ref=ref):
                self.assertTrue(check(SOURCES, [{"panels": [{"datasource": ref}]}], []))

    def test_hidden_dependencies(self):
        for model in ({"panels": [{"targets": [{"expr": "up"}]}]},
                      {"panels": [{"libraryPanel": {"uid": "l"}}]},
                      {"__requires": [{"type": "datasource", "id": "tempo"}]},
                      {"templating": {"list": [{"type": "datasource", "query": "mysql"}]}}):
            self.assertTrue(check(SOURCES, [dict({"panels": []}, **model)], []))

    def test_no_export_values_in_diagnostics(self):
        sources = SOURCES + [{"name": "private", "uid": "private", "type": "loki"}]
        errors = check(sources, [], [{"data": [{"datasourceUid": "private"}]}])
        self.assertEqual(len(errors), 2)
        self.assertNotIn("private", str(errors))

    def test_wrong_export_formats_are_rejected(self):
        for args in ((SOURCES * 2, [], []), (SOURCES, [{"spec": {}}], []),
                     (SOURCES, [], [{"data": [{}]}]), ([], [], {})):
            with self.assertRaises(ValueError):
                check(*args)
