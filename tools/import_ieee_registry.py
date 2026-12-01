#!/usr/bin/env python3
"""Generate an offline TSV of IEEE public MAC assignments; no physical addresses."""
import argparse
import csv
import hashlib
import io
import json
import re
import subprocess
from pathlib import Path
import tempfile
import unicodedata

SOURCES = {
    "MA-L": ("https://standards-oui.ieee.org/oui/oui.csv", 6, 1000),
    "MA-M": ("https://standards-oui.ieee.org/oui28/mam.csv", 7, 100),
    "MA-S": ("https://standards-oui.ieee.org/oui36/oui36.csv", 9, 100),
}
MAX_BYTES = 32 * 1024 * 1024

def parse_registry(raw, registry, width, minimum, conflicts=None):
    if not raw or len(raw) > MAX_BYTES:
        raise ValueError("Invalid registry size")
    reader = csv.DictReader(io.StringIO(raw.decode("utf-8-sig"), newline=""))
    if not {"Registry", "Assignment", "Organization Name"}.issubset(reader.fieldnames or []):
        raise ValueError("Unexpected CSV schema")
    records = {}
    for row in reader:
        if row["Registry"] != registry:
            raise ValueError("Unexpected registry type")
        prefix = row["Assignment"].strip().upper()
        if not re.fullmatch(r"[0-9A-F]{" + str(width) + "}", prefix):
            raise ValueError("Invalid assignment")
        name = " ".join(row["Organization Name"].split())
        name = "".join(c for c in name if not unicodedata.category(c).startswith("C"))[:160].strip()
        if not name:
            raise ValueError("Empty registrant")
        if conflicts is not None and prefix in conflicts:
            continue
        if prefix in records and records[prefix] != name:
            if conflicts is None:
                raise ValueError("Conflicting assignments")
            conflicts.add(prefix)
            del records[prefix]
            continue
        records[prefix] = name
    if len(records) < minimum:
        raise ValueError("Unexpectedly small registry")
    return records

def build(output, input_dir=None):
    merged = {}
    manifest = {"sources": {}}
    with tempfile.TemporaryDirectory() as tmp:
        for registry, (url, width, minimum) in SOURCES.items():
            target = Path(tmp) / (registry + ".csv")
            if input_dir is not None:
                raw = (input_dir / (registry + ".csv")).read_bytes()
            else:
                subprocess.run(["curl", "--fail", "--silent", "--show-error", "--location",
                                "--proto", "=https", "--proto-redir", "=https", "--connect-timeout", "15",
                                "--max-time", "90", "--max-filesize", str(MAX_BYTES), "--retry", "2",
                                "--output", str(target), url], check=True)
                raw = target.read_bytes()
            conflicts = set()
            records = parse_registry(raw, registry, width, minimum, conflicts)
            if conflicts:
                print(f"{registry}: omitted {len(conflicts)} ambiguous assignments")
            if merged.keys() & records.keys():
                raise ValueError("Overlapping identical prefix keys")
            merged.update(records)
            manifest["sources"][registry] = {"url": url, "sha256": hashlib.sha256(raw).hexdigest(), "records": len(records), "ambiguous_prefixes": sorted(conflicts)}
        if len(merged) > 200_000:
            raise ValueError("Registry exceeds application budget")
        data = ("# IEEE public listing; registrant is not verified device manufacturer\n" +
                "".join(f"{k}\t{v}\n" for k, v in sorted(merged.items()))).encode("utf-8")
        manifest["records"] = len(merged)
        manifest["tsv_sha256"] = hashlib.sha256(data).hexdigest()
        output.mkdir(parents=True, exist_ok=True)
        (output / "ieee_mac_registry.tsv").write_bytes(data)
        (output / "ieee_mac_registry.json").write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print(f"Generated {len(merged)} assignments; SHA256 {manifest['tsv_sha256']}")

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", type=Path, default=Path("app/src/main/assets"))
    parser.add_argument("--input-dir", type=Path, help="Local reviewed MA-L.csv, MA-M.csv, MA-S.csv instead of downloading")
    args = parser.parse_args()
    build(args.output, args.input_dir)
