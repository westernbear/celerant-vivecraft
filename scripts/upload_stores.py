#!/usr/bin/env python3
"""Uploads the built Celerant Vivecraft loader JARs to Modrinth and CurseForge.

Reads tokens from .env in the repository root (MODRINTH_API_TOKEN, CURSEFORGE_API_TOKEN),
reads the release changelog from CHANGELOG.md, and uploads the Fabric and NeoForge JARs from
build/libs. Existing versions with the same version number/file name are skipped.

Usage:
    python scripts/upload_stores.py [--version X.Y.Z] [--skip-modrinth] [--skip-curseforge]
"""

from __future__ import annotations

import argparse
import json
import pathlib
import sys
import urllib.error
import urllib.request
import uuid

ROOT = pathlib.Path(__file__).resolve().parent.parent
MODRINTH_PROJECT_ID = "WbLnXN3l"
MODRINTH_CELERANT_ID = "ff5U1PHn"
CURSEFORGE_PROJECT_ID = 1880868
CURSEFORGE_GAME_VERSIONS = {
    "Client": 9638,
    "Fabric": 7499,
    "NeoForge": 10150,
    "26.3": 17045,
    "Java 25": 14454,
}
LOADER_NAMES = {"fabric": "Fabric", "neoforge": "NeoForge"}
USER_AGENT = "westernbear/celerant-vivecraft-release-script"


def load_env() -> dict:
    env = {}
    path = ROOT / ".env"
    if not path.exists():
        return env
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        env[key.strip()] = value.strip().strip('"').strip("'")
    return env


def changelog_section(version: str) -> str:
    text = (ROOT / "CHANGELOG.md").read_text(encoding="utf-8")
    marker = f"## {version}"
    start = text.find(marker)
    if start < 0:
        return f"Celerant Vivecraft {version}"
    rest = text[start + len(marker):]
    next_heading = rest.find("\n## ")
    return (marker + (rest[:next_heading] if next_heading >= 0 else rest)).strip()


def multipart(fields: dict, files: dict) -> tuple[bytes, str]:
    boundary = "----celerant" + uuid.uuid4().hex
    chunks = []
    for name, value in fields.items():
        chunks.append(f"--{boundary}\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n".encode())
    for name, (filename, data, content_type) in files.items():
        chunks.append(
            f"--{boundary}\r\nContent-Disposition: form-data; name=\"{name}\"; filename=\"{filename}\"\r\n"
            f"Content-Type: {content_type}\r\n\r\n".encode() + data + b"\r\n")
    chunks.append(f"--{boundary}--\r\n".encode())
    return b"".join(chunks), f"multipart/form-data; boundary={boundary}"


def request(url: str, method: str, headers: dict, body: bytes | None = None):
    req = urllib.request.Request(url, method=method, headers={"User-Agent": USER_AGENT, **headers}, data=body)
    with urllib.request.urlopen(req, timeout=120) as response:
        raw = response.read().decode("utf-8", "replace")
        return response.status, json.loads(raw) if raw.strip() else None


def jar_paths(version: str) -> dict:
    return {
        "fabric": ROOT / "fabric" / "build" / "libs" / f"Celerant-Vivecraft-Fabric-{version}.jar",
        "neoforge": ROOT / "neoforge" / "build" / "libs" / f"Celerant-Vivecraft-NeoForge-{version}.jar",
    }


def upload_modrinth(env: dict, version: str, jars: dict, changelog: str) -> None:
    token = env.get("MODRINTH_API_TOKEN")
    if not token:
        raise SystemExit("MODRINTH_API_TOKEN missing from .env")
    headers = {"Authorization": "Bearer " + token}
    _, existing = request(f"https://api.modrinth.com/v2/project/{MODRINTH_PROJECT_ID}/version", "GET", headers)
    numbers = {v["version_number"] for v in existing or []}
    for loader, path in jars.items():
        version_number = f"{version}+{loader}"
        if version_number in numbers:
            print(f"modrinth: {version_number} already uploaded, skipping")
            continue
        metadata = {
            "name": f"Celerant Vivecraft {version} ({loader.capitalize()})",
            "version_number": version_number,
            "changelog": changelog,
            "dependencies": [{"project_id": MODRINTH_CELERANT_ID, "dependency_type": "required"}],
            "game_versions": ["26.3"],
            "version_type": "release",
            "loaders": [loader],
            "featured": False,
            "project_id": MODRINTH_PROJECT_ID,
            "file_parts": ["file"],
            "primary_file": "file",
        }
        body, content_type = multipart({"data": json.dumps(metadata)},
                                       {"file": (path.name, path.read_bytes(), "application/java-archive")})
        status, response = request("https://api.modrinth.com/v2/version", "POST",
                                   {**headers, "Content-Type": content_type}, body)
        print(f"modrinth: uploaded {path.name} -> {status} id={response.get('id') if response else '?'}")


def upload_curseforge(env: dict, version: str, jars: dict, changelog: str) -> None:
    token = env.get("CURSEFORGE_API_TOKEN")
    if not token:
        raise SystemExit("CURSEFORGE_API_TOKEN missing from .env")
    headers = {"X-Api-Token": token}
    for loader, path in jars.items():
        metadata = {
            "changelog": changelog,
            "changelogType": "markdown",
            "displayName": f"Celerant Vivecraft {version} ({LOADER_NAMES[loader]})",
            "releaseType": "release",
            "gameVersions": [CURSEFORGE_GAME_VERSIONS["Client"],
                             CURSEFORGE_GAME_VERSIONS[LOADER_NAMES[loader]],
                             CURSEFORGE_GAME_VERSIONS["26.3"],
                             CURSEFORGE_GAME_VERSIONS["Java 25"]],
            "relations": {"projects": [{"slug": "celerant", "type": "requiredDependency"}]},
        }
        body, content_type = multipart({"metadata": json.dumps(metadata)},
                                       {"file": (path.name, path.read_bytes(), "application/java-archive")})
        status, response = request(
            f"https://minecraft.curseforge.com/api/projects/{CURSEFORGE_PROJECT_ID}/upload-file",
            "POST", {**headers, "Content-Type": content_type}, body)
        print(f"curseforge: uploaded {path.name} -> {status} id={(response or {}).get('id')}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", default=None)
    parser.add_argument("--skip-modrinth", action="store_true")
    parser.add_argument("--skip-curseforge", action="store_true")
    parser.add_argument("--loaders", default="fabric,neoforge",
                        help="comma-separated loaders to upload (fabric,neoforge)")
    args = parser.parse_args()
    version = args.version
    if version is None:
        for line in (ROOT / "gradle.properties").read_text(encoding="utf-8").splitlines():
            if line.startswith("version="):
                version = line.split("=", 1)[1].strip()
    selected = [name.strip() for name in args.loaders.split(",") if name.strip()]
    jars = {loader: path for loader, path in jar_paths(version).items() if loader in selected}
    missing = [str(p) for p in jars.values() if not p.exists()]
    if missing:
        raise SystemExit("Missing built JARs: " + ", ".join(missing))
    env = load_env()
    changelog = changelog_section(version)
    if not args.skip_modrinth:
        upload_modrinth(env, version, jars, changelog)
    if not args.skip_curseforge:
        upload_curseforge(env, version, jars, changelog)


if __name__ == "__main__":
    main()
