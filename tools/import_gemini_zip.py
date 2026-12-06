#!/usr/bin/env python3
"""Safely import Gemini's Sflip source ZIP on the dedicated feature branch.

Default mode is a dry run. The GitHub Actions workflow invokes --apply --yes
only after a user manually dispatches it. This tool never commits or pushes.
"""
from __future__ import annotations

import argparse
import os
import re
import stat
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path, PurePosixPath

REPOSITORY = "Sarim4151/Sflip"
TARGET_BRANCH = "feature/in-app-diagnostics"
EXPECTED_ARCHIVE = "Sflip-feature-in-app-diagnostics-v2-fixed.zip"
MAX_FILES = 5000
MAX_TOTAL_BYTES = 300 * 1024 * 1024
MAX_FILE_BYTES = 100 * 1024 * 1024

PROTECTED_EXACT = {
    ".gitmodules", "gradlew", "gradlew.bat", "local.properties",
    "tools/import_gemini_zip.py",
}
PROTECTED_PREFIXES = (".git/", ".github/", "incoming/", "gradle/wrapper/")
PROTECTED_SUFFIXES = (".jks", ".keystore", ".pem", ".p12", ".pfx")
PROTECTED_NAMES = {".env", ".env.local", ".env.production"}


def fail(message: str) -> "NoReturn":
    print(f"ERROR: {message}", file=sys.stderr)
    raise SystemExit(2)


def git(root: Path, *args: str, check: bool = True) -> str:
    result = subprocess.run(
        ["git", *args], cwd=root, text=True, stdout=subprocess.PIPE,
        stderr=subprocess.PIPE, check=False
    )
    if check and result.returncode:
        fail(f"git {' '.join(args)} failed: {result.stderr.strip()}")
    return result.stdout.strip()


def safe_relative(name: str) -> str:
    if not name or "\x00" in name or "\\" in name:
        fail(f"Unsafe ZIP entry name: {name!r}")
    if name.startswith("/") or re.match(r"^[A-Za-z]:", name):
        fail(f"Absolute ZIP path is not allowed: {name!r}")
    path = PurePosixPath(name)
    if any(part in ("", ".", "..") for part in path.parts):
        fail(f"Path traversal or invalid path is not allowed: {name!r}")
    normalized = path.as_posix()
    if normalized in ("", "."):
        fail(f"Invalid empty ZIP path: {name!r}")
    return normalized


def is_protected(path: str) -> bool:
    lowered = path.lower()
    base = PurePosixPath(path).name.lower()
    if path in PROTECTED_EXACT or base in PROTECTED_NAMES:
        return True
    if any(lowered.startswith(prefix.lower()) for prefix in PROTECTED_PREFIXES):
        return True
    return lowered.endswith(PROTECTED_SUFFIXES)


def repository_root() -> Path:
    result = subprocess.run(
        ["git", "rev-parse", "--show-toplevel"], text=True,
        stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False
    )
    if result.returncode:
        fail("Run this tool inside a Git checkout of Sarim4151/Sflip.")
    return Path(result.stdout.strip()).resolve()


def validate_checkout(root: Path, expected_branch: str) -> None:
    branch = git(root, "branch", "--show-current")
    if branch != expected_branch:
        fail(f"Wrong branch: expected {expected_branch!r}, found {branch!r}.")
    remote = git(root, "remote", "get-url", "origin").rstrip("/")
    accepted = {
        "https://github.com/Sarim4151/Sflip.git",
        "https://github.com/Sarim4151/Sflip",
        "git@github.com:Sarim4151/Sflip.git",
    }
    if remote not in accepted:
        fail(f"Unexpected origin remote: {remote!r}. Refusing import.")
    status = git(root, "status", "--porcelain")
    if status:
        fail("Working tree is not clean. Existing changes will not be overwritten.")
    git(root, "fetch", "origin", expected_branch, "--quiet")
    local = git(root, "rev-parse", "HEAD")
    remote_head = git(root, "rev-parse", f"origin/{expected_branch}")
    if local != remote_head:
        fail("Checkout is not exactly at origin branch HEAD. No reset/rebase is performed.")


def archive_entries(archive: Path) -> list[tuple[zipfile.ZipInfo, str]]:
    if not zipfile.is_zipfile(archive):
        fail(f"Not a valid ZIP archive: {archive.name}")
    entries: list[tuple[zipfile.ZipInfo, str]] = []
    seen: set[str] = set()
    folded_seen: set[str] = set()
    total = 0
    try:
        with zipfile.ZipFile(archive) as zf:
            infos = zf.infolist()
            if len(infos) > MAX_FILES:
                fail(f"Too many ZIP entries ({len(infos)}; limit {MAX_FILES}).")
            for info in infos:
                if info.is_dir():
                    continue
                path = safe_relative(info.filename)
                mode = (info.external_attr >> 16) & 0xFFFF
                if stat.S_ISLNK(mode):
                    fail(f"Symbolic links are not allowed: {path}")
                if info.flag_bits & 0x1:
                    fail(f"Encrypted ZIP entry is not supported: {path}")
                if info.file_size > MAX_FILE_BYTES:
                    fail(f"File exceeds the per-file size limit: {path}")
                total += info.file_size
                if total > MAX_TOTAL_BYTES:
                    fail("ZIP expands beyond the 300 MiB safety limit.")
                folded = path.casefold()
                if path in seen or folded in folded_seen:
                    fail(f"Duplicate or case-colliding ZIP path: {path}")
                seen.add(path)
                folded_seen.add(folded)
                entries.append((info, path))
    except (zipfile.BadZipFile, OSError) as exc:
        fail(f"Could not read ZIP safely: {exc}")
    if not entries:
        fail("ZIP contains no files.")
    return entries


def strip_single_root(entries: list[tuple[zipfile.ZipInfo, str]]) -> list[tuple[zipfile.ZipInfo, str]]:
    roots = {PurePosixPath(path).parts[0] for _, path in entries}
    wrapper = next(iter(roots)) if len(roots) == 1 else ""
    # Strip only an unmistakable repository-export wrapper, never a real
    # project folder such as app/, docs/, or gradle/.
    is_wrapper = wrapper.lower().startswith(("sflip-", "sflip_")) or wrapper.lower() == "sflip"
    if is_wrapper and all(len(PurePosixPath(path).parts) > 1 for _, path in entries):
        result = []
        for info, path in entries:
            remainder = PurePosixPath(*PurePosixPath(path).parts[1:]).as_posix()
            if remainder and remainder != ".":
                result.append((info, remainder))
        return result
    return entries


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive", required=True)
    parser.add_argument("--expected-branch", default=TARGET_BRANCH)
    parser.add_argument("--apply", action="store_true", help="Apply files; default is dry-run.")
    parser.add_argument("--yes", action="store_true", help="Confirm non-interactively for workflow use.")
    args = parser.parse_args()
    if args.yes and not args.apply:
        fail("--yes requires --apply.")

    root = repository_root()
    validate_checkout(root, args.expected_branch)
    archive_rel = safe_relative(args.archive)
    archive = (root / archive_rel).resolve()
    if root not in archive.parents or not archive.is_file():
        fail("Archive must be an existing file inside this repository.")
    if archive.name != EXPECTED_ARCHIVE or archive_rel != f"incoming/{EXPECTED_ARCHIVE}":
        fail(f"Expected exactly incoming/{EXPECTED_ARCHIVE}; got {archive_rel!r}.")

    entries = strip_single_root(archive_entries(archive))
    allowed, skipped = [], []
    for info, path in entries:
        if is_protected(path):
            skipped.append(path)
        else:
            allowed.append((info, path))
    if not allowed:
        fail("No importable source files remain after safety exclusions.")

    additions, updates = [], []
    for _, path in allowed:
        destination = root / path
        cursor = root
        for part in PurePosixPath(path).parts:
            cursor = cursor / part
            if cursor.is_symlink():
                fail(f"Refusing to write through a symbolic link: {path}")
        if destination.exists() and not destination.is_file():
            fail(f"Destination is not a regular file: {path}")
        (updates if destination.exists() else additions).append(path)

    print(f"Repository: {REPOSITORY}\nBranch: {args.expected_branch}\nArchive: {archive_rel}")
    print(f"Importable files: {len(allowed)} ({len(additions)} new, {len(updates)} replacements)")
    for path in additions:
        print(f"  ADD     {path}")
    for path in updates:
        print(f"  UPDATE  {path}")
    if skipped:
        print(f"Protected entries skipped: {len(skipped)}")
        for path in skipped[:50]:
            print(f"  SKIP    {path}")
    if not args.apply:
        print("\nDRY RUN ONLY. No repository files were changed.")
        return 0
    if not args.yes and input("\nType APPLY to continue: ").strip() != "APPLY":
        print("Cancelled; no files changed.")
        return 1

    with tempfile.TemporaryDirectory(prefix="sflip-gemini-import-") as temp:
        staging = Path(temp)
        with zipfile.ZipFile(archive) as zf:
            for info, path in allowed:
                staged = staging / path
                staged.parent.mkdir(parents=True, exist_ok=True)
                with zf.open(info, "r") as src, staged.open("wb") as dst:
                    while True:
                        chunk = src.read(1024 * 1024)
                        if not chunk:
                            break
                        dst.write(chunk)
        for _, path in allowed:
            source, destination = staging / path, root / path
            destination.parent.mkdir(parents=True, exist_ok=True)
            os.replace(source, destination)

    print("\nImport applied. No commit or push was performed by this script.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
