#!/usr/bin/env python3
"""Produce an inspectable runtime-license inventory from exact Maven POMs/archives.
No license is guessed from a package name; unresolved metadata stays explicit.
Run :app:exportReleaseDependencyInventory before this script.
"""
import argparse
import hashlib
import io
import json
import re
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

NS = {"m": "http://maven.apache.org/POM/4.0.0"}
REPOS = ("https://dl.google.com/dl/android/maven2/", "https://repo.maven.apache.org/maven2/")


def pom_path(coordinate, cache, fetched, fetch):
    group, artifact, version = coordinate.split(":")
    if not all(part not in (".", "..") and re.fullmatch(r"[A-Za-z0-9_.+\-]+", part) for part in (group, artifact, version)):
        return None
    candidates = list((cache / group / artifact / version).glob("*/*.pom"))
    if candidates:
        return sorted(candidates)[0]
    path = fetched / group / artifact / version / f"{artifact}-{version}.pom"
    if path.exists():
        return path
    if fetch:
        suffix = f"{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.pom"
        for repo in REPOS:
            try:
                with urllib.request.urlopen(repo + suffix, timeout=15) as response:
                    data = response.read(2_000_001)
                if len(data) > 2_000_000:
                    continue
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(data)
                return path
            except (urllib.error.URLError, TimeoutError):
                continue
    return None


def licenses(coordinate, cache, fetched, fetch, seen=None):
    seen = set() if seen is None else seen
    if coordinate in seen or len(seen) >= 8:
        return [], None
    seen.add(coordinate)
    path = pom_path(coordinate, cache, fetched, fetch)
    if path is None:
        return [], None
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError:
        return [], str(path)
    ns_match = re.match(r"^\{([^}]+)\}", root.tag)
    if ns_match:
        ns = {"m": ns_match.group(1)}
        prefix = "m:"
    else:
        ns = {}
        prefix = ""
    values = [(item.findtext(f"{prefix}name", "", ns).strip(), item.findtext(f"{prefix}url", "", ns).strip())
              for item in root.findall(f"{prefix}licenses/{prefix}license", ns)]
    if values:
        return values, hashlib.sha256(path.read_bytes()).hexdigest()
    parent = root.find(f"{prefix}parent", ns)
    if parent is not None:
        parts = [parent.findtext(f"{prefix}{name}", "", ns) for name in ("groupId", "artifactId", "version")]
        if all(parts):
            return licenses(":".join(parts), cache, fetched, fetch, seen)
    return [], hashlib.sha256(path.read_bytes()).hexdigest()


def notices_in_archive(data):
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as archive:
            for info in archive.infolist():
                upper = info.filename.upper()
                basename = upper.rsplit("/", 1)[-1]
                if (upper.startswith("META-INF/") or "/" not in upper) and basename.startswith(("LICENSE", "NOTICE", "COPYING")) and info.file_size <= 1_000_000:
                    raw = archive.read(info)
                    if b"\0" not in raw:
                        yield info.filename, raw.decode("utf-8", errors="replace")
            if "classes.jar" in archive.namelist():
                yield from notices_in_archive(archive.read("classes.jar"))
    except zipfile.BadZipFile:
        return


def build(inventory, cache, fetched, output, fetch=False):
    overrides_file = Path(__file__).with_name("license-overrides.json")
    overrides = json.loads(overrides_file.read_text()) if overrides_file.exists() else {}
    coordinates = sorted(set(line.strip() for line in inventory.read_text().splitlines() if line.strip()))
    lines = ["Tomevo — third-party runtime dependency report", "Generated from the exact resolved release graph.",
             "This metadata/notice inventory is not a legal clearance. SDK terms and model/data licenses also apply.",
             "Google ML Kit: https://developers.google.com/ml-kit/terms", "ML Kit GenAI: https://developers.google.com/ml-kit/genai/terms",
             "Google Translate badge: official attribution ZIP, png/color-regular@3x.png (unmodified).", ""]
    unresolved = []
    copied_notices = {}
    copyleft = []
    for coordinate in coordinates:
        values, digest = licenses(coordinate, cache, fetched, fetch)
        lines.extend(["Coordinate: " + coordinate, "POM license metadata SHA-256: " + (digest or "unavailable")])
        if not values and coordinate in overrides:
            evidence = overrides[coordinate]
            values = [(evidence["license"], evidence["license_url"])]
            lines.append("License evidence (upstream declaration, POM omitted license): " + evidence["evidence_url"])
        if not values:
            unresolved.append(coordinate)
            lines.append("License: UNRESOLVED — review upstream POM / SDK terms")
        for name, url in values:
            lines.extend(["License: " + name, "License URL: " + url])
            if re.search(r"\b(?:GPL|AGPL|LGPL)\b|general public license", name, re.I):
                copyleft.append(coordinate)
        group, artifact, version = coordinate.split(":")
        archives = sorted((cache / group / artifact / version).glob("*/*"))
        for archive in archives:
            if archive.suffix in (".jar", ".aar"):
                for name, text in notices_in_archive(archive.read_bytes()):
                    key = hashlib.sha256(text.encode()).hexdigest()
                    copied_notices.setdefault(key, (coordinate, name, text))
        lines.append("")
    lines.extend(["Unresolved license metadata: " + str(len(unresolved)), *unresolved,
                  "Copyleft metadata flags: " + str(len(set(copyleft))), *sorted(set(copyleft)), "",
                  "Redistributed license/notice text extracted from runtime artifacts:"])
    for coordinate, name, text in sorted(copied_notices.values()):
        lines.extend(["", f"--- {coordinate} / {name} ---", text.strip()])
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text("\n".join(lines).rstrip() + "\n")
    print(f"{len(coordinates)} dependencies; {len(unresolved)} unresolved POM license entries; {len(set(copyleft))} copyleft flags; {len(copied_notices)} distinct bundled notices")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--inventory", type=Path, default=Path("app/build/reports/dependencies/release-runtime.txt"))
    parser.add_argument("--cache", type=Path, default=Path.home() / ".gradle/caches/modules-2/files-2.1")
    parser.add_argument("--fetched", type=Path, default=Path("/tmp/lexpira-release-poms"))
    parser.add_argument("--output", type=Path, default=Path("app/src/main/assets/legal/third-party.txt"))
    parser.add_argument("--fetch-missing", action="store_true")
    args = parser.parse_args()
    build(args.inventory, args.cache, args.fetched, args.output, args.fetch_missing)
