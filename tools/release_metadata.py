"""Generate update.json and SHA256SUMS from the actual signed APK."""
import argparse
import hashlib
import json
import re
import subprocess
from pathlib import Path

PACKAGE = "com.langhost"
VERSION = re.compile(r"(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})\.(0|[1-9][0-9]{0,8})")
MAX_BYTES = 128 * 1024 * 1024
MAX_CODE = 2_100_000_000


def apk_identity(aapt, apk):
    output = subprocess.run([str(aapt), "dump", "badging", str(apk)],
                            check=True, capture_output=True, text=True, timeout=30).stdout
    line = next((line for line in output.splitlines() if line.startswith("package: ")), "")
    match = re.match(r"package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", line)
    if not match:
        raise ValueError("APK identity unavailable")
    package, code, version = match.groups()
    if package != PACKAGE or not VERSION.fullmatch(version) or not 1 <= int(code) <= MAX_CODE:
        raise ValueError("Invalid release APK identity")
    return package, int(code), version


def generate(apk, package, code, version, previous_code, tag):
    if package != PACKAGE or not VERSION.fullmatch(version):
        raise ValueError("Invalid package/version")
    if not 5 <= previous_code < code <= MAX_CODE:
        raise ValueError("Release versionCode must increase")
    if tag != f"v{version}" or apk.name != f"LanGhost-{version}.apk":
        raise ValueError("APK/tag version mismatch")
    size = apk.stat().st_size
    if not 1 <= size <= MAX_BYTES:
        raise ValueError("APK size outside limits")
    digest = hashlib.sha256()
    with apk.open("rb") as stream:
        for chunk in iter(lambda: stream.read(65536), b""):
            digest.update(chunk)
    return dict(schemaVersion=1, packageName=package, versionName=version,
                versionCode=code, apkAsset=apk.name, sizeBytes=size, sha256=digest.hexdigest())


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--aapt", required=True, type=Path)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--previous-code", required=True, type=int)
    args = parser.parse_args()
    package, code, version = apk_identity(args.aapt, args.apk)
    metadata = generate(args.apk, package, code, version, args.previous_code, args.tag)
    (args.apk.parent / "update.json").write_text(json.dumps(metadata, indent=2) + "\n", encoding="utf-8")
    (args.apk.parent / "SHA256SUMS.txt").write_text(
        f"{metadata['sha256']}  {args.apk.name}\n", encoding="utf-8")


if __name__ == "__main__":
    main()
