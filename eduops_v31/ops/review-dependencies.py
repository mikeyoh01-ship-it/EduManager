"""Generate an application CycloneDX inventory from a Boot JAR, Maven repository and npm lock."""
import argparse
import hashlib
from io import BytesIO
import json
from pathlib import Path
import re
import urllib.request
import xml.etree.ElementTree as ET
from zipfile import ZipFile


def licenses(repo, pom):
    visited = set()
    while pom.is_file():
        if pom in visited:
            raise ValueError("Circular POM parent")
        visited.add(pom)
        model = ET.parse(pom)
        names = [n.text.strip() for n in model.findall("./{*}licenses/{*}license/{*}name") if n.text]
        if names:
            return names
        parent = model.find("./{*}parent")
        if parent is None:
            break
        group, name, version = (parent.findtext("{*}" + key) for key in ("groupId", "artifactId", "version"))
        pom = repo / group.replace(".", "/") / name / version / f"{name}-{version}.pom"
    return []


def inventory(jar, repo, lock):
    poms = {}
    for pom in repo.rglob("*.pom"):
        poms.setdefault(pom.stem, []).append(pom)
    with ZipFile(jar) as app:
        for path in sorted(app.namelist()):
            if not path.startswith("BOOT-INF/lib/") or not path.endswith(".jar"):
                continue
            stem = Path(path).stem
            matches = poms.get(stem, [])
            if len(matches) == 1:
                pom = matches[0]
                *parts, name, version, _ = pom.relative_to(repo).parts
                group = ".".join(parts)
                names = licenses(repo, pom)
            elif stem.startswith("spring-boot-jarmode-tools-"):
                with ZipFile(BytesIO(app.read(path))) as tools:
                    text = b" ".join(tools.read("META-INF/LICENSE.txt").split())
                    if not text.startswith(b"Apache License Version 2.0"):
                        raise ValueError("Review Spring Boot tools license")
                group, name, version = "org.springframework.boot", "spring-boot-jarmode-tools", stem.removeprefix("spring-boot-jarmode-tools-")
                names = ["Apache License, Version 2.0"]
            else:
                raise ValueError(f"Expected one POM for {stem}, found {len(matches)}")
            yield dict(type="library", group=group, name=name, version=version,
                       purl=f"pkg:maven/{group}/{name}@{version}",
                       hashes=[{"alg": "SHA-256", "content": hashlib.sha256(app.read(path)).hexdigest()}],
                       licenses=[{"license": {"name": n}} for n in names])
    seen = set()
    for path, package in json.loads(lock.read_bytes())["packages"].items():
        if not path or package.get("dev"):
            continue
        name = package.get("name", path.split("node_modules/")[-1])
        version = package["version"]
        url = f"pkg:npm/{name.replace('@', '%40')}@{version}"
        if url in seen:
            continue
        seen.add(url)
        yield dict(type="library", name=name.split("/")[-1], version=version, purl=url,
                   **({"group": name.split("/")[0]} if "/" in name else {}),
                   licenses=[{"license": {"name": package["license"]}}] if package.get("license") else [])


def verify_tomcat(components, pom):
    """Check the packaged runtime against an explicit Tomcat override, when present."""
    override = ET.parse(pom).find("./{*}properties/{*}tomcat.version")
    if override is None:
        return
    version = (override.text or "").strip()
    embedded = [c for c in components if c.get("group") == "org.apache.tomcat.embed"]
    modules = set()
    for component in embedded:
        name = component["name"]
        if name in modules:
            raise ValueError(f"Duplicate packaged Tomcat module: {name}")
        modules.add(name)
    if (not version or "tomcat-embed-core" not in modules
            or any(c["version"] != version for c in embedded)):
        raise ValueError("Packaged Tomcat libraries disagree with pom.xml tomcat.version")
    print("Verified embedded Tomcat", version, "libraries", len(embedded))


def notice_index(jar, components):
    """Index embedded notices without extracting files or guessing license terms."""
    libraries = {c["hashes"][0]["content"]: c for c in components if c["purl"].startswith("pkg:maven/")}
    entries = []
    with ZipFile(jar) as app:
        for member in sorted(app.namelist()):
            if not member.startswith("BOOT-INF/lib/") or not member.endswith(".jar"):
                continue
            data = app.read(member)
            digest = hashlib.sha256(data).hexdigest()
            component = libraries.pop(digest, None)
            if component is None:
                raise ValueError(f"Unmatched or duplicate library: {member}")
            files = {}
            with ZipFile(BytesIO(data)) as lib:
                for item in lib.infolist():
                    if item.is_dir() or item.filename.lower().endswith(".class"):
                        continue
                    if not re.match(r"(?i)^(licen[cs]e|notice|copying|copyright|dependencies|third[-_ ]?party)\b",
                                    Path(item.filename).name):
                        continue
                    content = lib.read(item)
                    if not content.strip() or item.filename in files:
                        raise ValueError(f"Empty or duplicate notice: {member}/{item.filename}")
                    files[item.filename] = hashlib.sha256(content).hexdigest()
            entries.append(dict(purl=component["purl"], jarSha256=digest,
                                declared=[l["license"]["name"] for l in component["licenses"]],
                                embeddedSha256=files))
    if libraries or not entries:
        raise ValueError("Incomplete backend notice inventory")
    return sorted(entries, key=lambda entry: entry["purl"])


def write_report(output, data, *, sort_keys=False):
    # Keep evidence hashes independent of the host's text-mode line endings.
    output.write_bytes(json.dumps(data, indent=2, sort_keys=sort_keys).encode("utf-8"))


def scan(components, output):
    # Only public Maven coordinates. Never upload the application, lockfile or local paths.
    queries = [{"package": {"ecosystem": "Maven", "name": c["group"] + ":" + c["name"]},
                "version": c["version"]} for c in components if c["purl"].startswith("pkg:maven/")]
    if not queries:
        raise ValueError("Empty backend inventory")
    req = urllib.request.Request("https://api.osv.dev/v1/querybatch", json.dumps({"queries": queries}).encode(),
                                 {"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=45) as response:
        results = json.load(response)["results"]
    if len(results) != len(queries) or any(r.get("next_page_token") for r in results):
        raise ValueError("Incomplete OSV response")
    findings = {q["package"]["name"] + "@" + q["version"]: r["vulns"]
                for q, r in zip(queries, results) if r.get("vulns")}
    write_report(output, {"checked": len(queries), "findings": findings})
    print("OSV", len(queries), "affected", len(findings))
    if findings:
        raise SystemExit(1)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("jar", type=Path)
    parser.add_argument("repo", type=Path)
    parser.add_argument("--osv", action="store_true")
    parser.add_argument("--notices", action="store_true", help="Index backend license and notice files")
    args = parser.parse_args()
    lock = Path(__file__).resolve().parents[1] / "frontend/package-lock.json"
    components = list(inventory(args.jar, args.repo, lock))
    verify_tomcat(components, lock.parents[1] / "backend/pom.xml")
    if not any(c["purl"].startswith("pkg:maven/") for c in components):
        raise ValueError("No nested Maven libraries")
    bom = {"bomFormat": "CycloneDX", "specVersion": "1.5", "version": 1, "components": components}
    out = args.jar.parent
    write_report(out / "application.cdx.json", bom)
    missing = [c["purl"] for c in components if not c["licenses"]]
    print("Components", len(components), "missing declarations", missing)
    if missing:
        raise SystemExit(1)
    if args.notices:
        entries = notice_index(args.jar, components)
        write_report(out / "backend-notices.json", entries, sort_keys=True)
        print("Backend libraries", len(entries), "without matched files", sum(not e["embeddedSha256"] for e in entries))
    if args.osv:
        scan(components, out / "osv.json")
