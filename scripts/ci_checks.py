"""Fail-closed checks for Android CI results and release upgrade inputs."""
import argparse
import hashlib
import json
import pathlib
import re

PACKAGE = "dev.yummyglass.app.alpha"
VERSION = re.compile(r"[0-9]+\.[0-9]+\.[0-9]+(?:-[A-Za-z0-9]+(?:\.[A-Za-z0-9]+)*)?")
PACKAGE_LINE = re.compile(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", re.M)


def instrumentation_count(log):
    counts = re.findall(r"^OK \(([1-9][0-9]*) tests?\)\s*$", log, re.M)
    if len(counts) != 1 or re.search(r"FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed", log):
        raise ValueError("Instrumentation did not report a nonempty successful run")
    return int(counts[0])


def manifest_version(badging):
    matches = PACKAGE_LINE.findall(badging)
    if len(matches) != 1 or re.search(r"^application-debuggable\s*$", badging, re.M):
        raise ValueError("Missing or debuggable release package")
    package, code, version = matches[0]
    if package != PACKAGE or not VERSION.fullmatch(version) or not 1 <= int(code) <= 2100000000:
        raise ValueError("Unexpected release package or version")
    return version, int(code)


def release_version(metadata, badging):
    version, code = manifest_version(badging)
    elements = metadata.get("elements", [])
    if metadata.get("applicationId") != PACKAGE or len(elements) != 1:
        raise ValueError("Unexpected Gradle output metadata")
    if elements[0].get("versionName") != version or elements[0].get("versionCode") != code:
        raise ValueError("Gradle metadata and APK disagree")
    return version, code


def verify_upgrade(previous, current, tag):
    old_version, old_code = manifest_version(previous)
    new_version, new_code = manifest_version(current)
    if tag != "v" + old_version or new_code <= old_code or new_version == old_version:
        raise ValueError("Upgrade requires the exact previous release and a newer version")


def verify_baseline(root, tag):
    if not tag.startswith("v") or not VERSION.fullmatch(tag[1:]):
        raise ValueError("Invalid previous release tag")
    name = "Yammi-" + tag[1:] + ".apk"
    file = root / name
    checksum = (root / "SHA256SUMS").read_text(encoding="utf-8").splitlines()
    if len(checksum) != 1:
        raise ValueError("Expected one checksum")
    match = re.fullmatch(r"([0-9a-f]{64})  " + re.escape(name), checksum[0])
    if not match or not file.is_file():
        raise ValueError("Unexpected checksum or APK name")
    with file.open("rb") as stream:
        actual = hashlib.file_digest(stream, "sha256").hexdigest()
    if actual != match[1]:
        raise ValueError("Previous APK checksum mismatch")
    return file


def main():
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="command", required=True)
    instrument = sub.add_parser("instrumentation")
    instrument.add_argument("log", type=pathlib.Path)
    version = sub.add_parser("version")
    version.add_argument("metadata", type=pathlib.Path)
    version.add_argument("badging", type=pathlib.Path)
    upgrade = sub.add_parser("upgrade")
    upgrade.add_argument("previous", type=pathlib.Path)
    upgrade.add_argument("current", type=pathlib.Path)
    upgrade.add_argument("tag")
    baseline = sub.add_parser("baseline")
    baseline.add_argument("directory", type=pathlib.Path)
    baseline.add_argument("tag")
    args = parser.parse_args()
    if args.command == "instrumentation":
        print(instrumentation_count(args.log.read_text(encoding="utf-8", errors="replace")))
    elif args.command == "version":
        print(*release_version(json.loads(args.metadata.read_text(encoding="utf-8")), args.badging.read_text(encoding="utf-8")))
    elif args.command == "upgrade":
        verify_upgrade(args.previous.read_text(encoding="utf-8"), args.current.read_text(encoding="utf-8"), args.tag)
    elif args.command == "baseline":
        print(verify_baseline(args.directory, args.tag))


if __name__ == "__main__":
    main()
