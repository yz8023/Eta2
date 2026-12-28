#!/usr/bin/env python3
"""Safely extract the user-supplied ARTEX source snapshot for a release build."""

from __future__ import annotations

import argparse
import re
import stat
import zipfile
from pathlib import Path, PurePosixPath

MAX_ENTRIES = 5_000
MAX_UNCOMPRESSED_BYTES = 128 * 1024 * 1024
EXPECTED_ROOT = "ARTEX-main"


def safe_extract(source: Path, destination: Path, version: str) -> Path:
    destination.mkdir(parents=True, exist_ok=False)
    root = destination / EXPECTED_ROOT
    total_size = 0
    count = 0

    with zipfile.ZipFile(source) as archive:
        entries = archive.infolist()
        if len(entries) > MAX_ENTRIES:
            raise ValueError("source archive contains too many entries")

        for info in entries:
            path = PurePosixPath(info.filename)
            if (
                path.is_absolute()
                or not path.parts
                or path.parts[0] != EXPECTED_ROOT
                or any(part in {"", ".", ".."} for part in path.parts)
                or "\\" in info.filename
            ):
                raise ValueError(f"unsafe archive path: {info.filename!r}")

            mode = (info.external_attr >> 16) & 0xFFFF
            if stat.S_ISLNK(mode):
                raise ValueError(f"symlink entries are not accepted: {info.filename!r}")

            total_size += info.file_size
            count += 1
            if total_size > MAX_UNCOMPRESSED_BYTES:
                raise ValueError("source archive expands beyond the size limit")

            target = destination.joinpath(*path.parts)
            resolved = target.resolve()
            if not resolved.is_relative_to(destination.resolve()):
                raise ValueError(f"archive entry escapes its destination: {info.filename!r}")
            if info.is_dir():
                target.mkdir(parents=True, exist_ok=True)
                continue

            target.parent.mkdir(parents=True, exist_ok=True)
            with archive.open(info) as reader, target.open("xb") as writer:
                while chunk := reader.read(1024 * 1024):
                    writer.write(chunk)
            target.chmod(0o755 if mode & 0o111 else 0o644)

    required = (
        root / "go.mod",
        root / "go.sum",
        root / "web/package-lock.json",
        root / "LICENSE",
        root / "CHANGELOG.md",
    )
    if any(not item.is_file() for item in required):
        raise ValueError("ARTEX source snapshot is missing required build or license files")

    changelog = (root / "CHANGELOG.md").read_text(encoding="utf-8")
    if not re.search(rf"^##\s+\[{re.escape(version)}\]\s+-", changelog, re.MULTILINE):
        raise ValueError("ARTEX release tag does not match the source changelog version")

    go_mod = (root / "go.mod").read_text(encoding="utf-8")
    if not re.search(r"(?m)^module github\.com/Autumn-27/artex\s*$", go_mod):
        raise ValueError("ARTEX Go module path did not match the expected repository")

    license_text = (root / "LICENSE").read_text(encoding="utf-8", errors="replace")
    if "GNU AFFERO GENERAL PUBLIC LICENSE" not in license_text:
        raise ValueError("ARTEX source license is missing or unrecognized")

    print(f"extracted_files={count}")
    print(f"expanded_bytes={total_size}")
    print(f"source_version={version}")
    return root


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source", required=True, type=Path)
    parser.add_argument("--destination", required=True, type=Path)
    parser.add_argument("--version", required=True)
    args = parser.parse_args()
    safe_extract(args.source, args.destination, args.version)


if __name__ == "__main__":
    main()
