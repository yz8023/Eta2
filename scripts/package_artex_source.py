#!/usr/bin/env python3
"""Create a bounded, deterministic source archive for the patched ARTEX runtime."""

from __future__ import annotations

import argparse
import os
import stat
import zipfile
from pathlib import Path

MAX_ENTRIES = 5_000
MAX_UNCOMPRESSED_BYTES = 256 * 1024 * 1024
EXCLUDED_DIRS = {".git", ".next", ".turbo", "coverage", "node_modules", "out"}
EXAMPLE_ENV_FILES = {".env.example", ".env.sample", ".env.template"}


def package_source(source_root: Path, output: Path) -> tuple[int, int]:
    root = source_root.resolve(strict=True)
    if not root.is_dir() or root.name != "ARTEX-main":
        raise ValueError("source root must be the extracted ARTEX-main directory")

    files: list[Path] = []
    total_size = 0
    for current, directories, names in os.walk(root, followlinks=False):
        current_path = Path(current)
        directories[:] = sorted(
            name
            for name in directories
            if name not in EXCLUDED_DIRS and not name.startswith(".cache")
        )
        if any((current_path / name).is_symlink() for name in directories):
            raise ValueError(f"source tree contains a symlink directory: {current_path}")
        for name in sorted(names):
            path = current_path / name
            if path.is_symlink():
                raise ValueError(f"source tree contains a symlink file: {path}")
            if name == ".env" or (name.startswith(".env.") and name not in EXAMPLE_ENV_FILES):
                raise ValueError(f"source tree contains a non-example environment file: {path}")
            if not path.is_file():
                continue
            total_size += path.stat().st_size
            files.append(path)
            if len(files) > MAX_ENTRIES:
                raise ValueError("ARTEX source has too many files")
            if total_size > MAX_UNCOMPRESSED_BYTES:
                raise ValueError("ARTEX source exceeds the uncompressed size limit")

    required = (root / "LICENSE", root / "web" / "LICENSE", root / "go.mod", root / "go.sum")
    if any(not path.is_file() for path in required):
        raise ValueError("ARTEX source package is missing source or license files")
    if not any(path.is_file() for path in (root / "server" / "webui" / "dist").glob("index.html")):
        raise ValueError("ARTEX source package is missing the built embedded Web UI")

    output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(
        output,
        mode="w",
        compression=zipfile.ZIP_DEFLATED,
        compresslevel=9,
        strict_timestamps=True,
    ) as archive:
        for path in files:
            relative = path.relative_to(root.parent).as_posix()
            info = zipfile.ZipInfo(relative, date_time=(2020, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.create_system = 3
            mode = stat.S_IMODE(path.stat().st_mode)
            info.external_attr = (stat.S_IFREG | mode) << 16
            archive.writestr(info, path.read_bytes(), compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)

    return len(files), total_size


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-root", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    count, size = package_source(args.source_root, args.output)
    print(f"source_files={count}")
    print(f"source_expanded_bytes={size}")
    print(f"source_archive_bytes={args.output.stat().st_size}")


if __name__ == "__main__":
    main()
