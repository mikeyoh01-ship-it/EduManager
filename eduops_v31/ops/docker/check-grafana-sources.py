"""Inspect local Grafana datasource, classic dashboard and alert exports without logging values."""
import argparse
import json
from pathlib import Path


def records(value):
    if not isinstance(value, list) or not all(isinstance(item, dict) for item in value):
        raise ValueError
    return value


def alert_rules(export):
    if isinstance(export, list):
        return records(export)
    if (not isinstance(export, dict) or export.get("apiVersion") != 1
            or "rules" in export):
        raise ValueError
    return [rule for group in records(export.get("groups"))
            for rule in records(group.get("rules"))]


def unique_object(pairs):
    obj = dict(pairs)
    if len(obj) != len(pairs):
        raise ValueError
    return obj


def review(sources, dashboards, alerts):
    uids = {}
    names = {}
    issues = []
    organizations = set()

    def collect_org(record):
        for key in ("orgId", "orgID"):
            if key in record:
                value = record[key]
                if type(value) is not int or value < 1:
                    raise ValueError
                organizations.add(value)

    for index, source in enumerate(records(sources)):
        collect_org(source)
        for key, mapping in (("uid", uids), ("name", names)):
            value = source.get(key)
            if not isinstance(value, str) or not value.strip() or value in mapping:
                raise ValueError
            mapping[value] = source.get("type")
        if source.get("type") != "prometheus":
            issues.append(f"source[{index}]: non-Prometheus or missing type")
    if "prometheus" not in uids.values():
        issues.append("No Prometheus datasource")

    def supported(ref, uid_only):
        if isinstance(ref, dict):
            kind, uid = ref.get("type"), ref.get("uid")
            if (kind, uid) in (("grafana", "-- Grafana --"), ("__expr__", "__expr__")):
                return True
            return kind in (None, "prometheus") and uids.get(uid) == "prometheus"
        if not isinstance(ref, str) or ref.startswith("$"):
            return False
        if uid_only and ref == "__expr__":
            return True
        return (uids if uid_only else names).get(ref) == "prometheus"

    def inspect(node, location):
        if isinstance(node, list):
            for child in node:
                inspect(child, location)
        elif isinstance(node, dict):
            if "libraryPanel" in node:
                issues.append(f"{location}: review external library panel")
            for key, value in node.items():
                if key in ("datasource", "datasourceUid"):
                    if not supported(value, key == "datasourceUid"):
                        issues.append(f"{location}: unsupported or unresolved {key}")
                elif key in ("__inputs", "__requires"):
                    for entry in records(value):
                        if (str(entry.get("type")).lower() == "datasource"
                                and entry.get("pluginId", entry.get("id")) != "prometheus"):
                            issues.append(f"{location}: unsupported datasource dependency")
                else:
                    inspect(value, location)
            if node.get("type") == "datasource" and node.get("query") != "prometheus":
                issues.append(f"{location}: review datasource variable")
            if node.get("targets") and "datasource" not in node:
                if any("datasource" not in target for target in records(node["targets"])):
                    issues.append(f"{location}: implicit datasource")

    for index, document in enumerate(dashboards):
        if not isinstance(document, dict):
            raise ValueError
        model = document.get("dashboard", document)
        if not isinstance(model, dict) or not isinstance(model.get("panels"), list):
            raise ValueError
        collect_org(document)
        collect_org(model)
        if isinstance(document.get("meta"), dict):
            collect_org(document["meta"])
        records(model["panels"])
        location = f"dashboard[{index}]"
        for section in ("templating", "annotations"):
            settings = model.get(section, {})
            if not isinstance(settings, dict):
                raise ValueError
            for entry in records(settings.get("list", [])):
                if (section == "annotations" or entry.get("type") in ("query", "adhoc")) and "datasource" not in entry:
                    issues.append(f"{location}: implicit {section} datasource")
        inspect(model, location)
    rules = alert_rules(alerts)
    if isinstance(alerts, dict):
        collect_org(alerts)
        for group in alerts["groups"]:
            collect_org(group)
    for index, rule in enumerate(rules):
        collect_org(rule)
        if not records(rule.get("data")):
            raise ValueError
        for query in rule["data"]:
            if not isinstance(query.get("datasourceUid"), str):
                raise ValueError
        inspect(rule, f"alert[{index}]")
    if len(organizations) > 1:
        issues.append("Conflicting organization IDs. Review each organization separately.")
    return issues, len(rules)


def check(sources, dashboards, alerts):
    return review(sources, dashboards, alerts)[0]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sources", type=Path, required=True)
    parser.add_argument("--alerts", type=Path, required=True)
    parser.add_argument("dashboards", nargs="+", type=Path)
    args = parser.parse_args()

    def load(path):
        return json.loads(path.read_text(encoding="utf-8-sig"), object_pairs_hook=unique_object)

    try:
        sources = load(args.sources)
        issues, count = review(sources, [load(p) for p in args.dashboards], load(args.alerts))
    except (OSError, ValueError, TypeError, RecursionError):
        parser.error("Invalid export. Check JSON keys, organization IDs and unique datasource IDs.")
    print(f"Sources: {len(sources)}, dashboards: {len(args.dashboards)}, alerts: {count}")
    for issue in sorted(set(issues)):
        print(issue)
    return 1 if issues else 0


if __name__ == "__main__":
    raise SystemExit(main())
