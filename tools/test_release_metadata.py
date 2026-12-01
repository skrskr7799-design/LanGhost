import hashlib
import tempfile
import unittest
from pathlib import Path

from release_metadata import generate


class ReleaseMetadataTests(unittest.TestCase):
    def test_contract_and_hash(self):
        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory) / "LanGhost-1.0.1.apk"
            apk.write_bytes(b"fixture, not an actual APK")
            result = generate(apk, "com.langhost", 6, "1.0.1", 5, "v1.0.1")
            self.assertEqual(result, {
                "schemaVersion": 1, "packageName": "com.langhost", "versionName": "1.0.1",
                "versionCode": 6, "apkAsset": apk.name, "sizeBytes": apk.stat().st_size,
                "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
            })

    def test_rejects_wrong_identity_tag_or_non_increasing_code(self):
        with tempfile.TemporaryDirectory() as directory:
            apk = Path(directory) / "LanGhost-1.0.1.apk"
            apk.write_bytes(b"fixture")
            for package, code, version, prior, tag in [
                ("other.app", 6, "1.0.1", 5, "v1.0.1"),
                ("com.langhost", 5, "1.0.1", 5, "v1.0.1"),
                ("com.langhost", 6, "1.0.1", 7, "v1.0.1"),
                ("com.langhost", 6, "1.0.1", 0, "v1.0.1"),
                ("com.langhost", 6, "1.0.1", 5, "v1.0.2"),
                ("com.langhost", 6, "1.0.2", 5, "v1.0.2"),
                ("com.langhost", 6, "1.0.1-beta", 5, "v1.0.1-beta"),
            ]:
                with self.subTest(tag=tag, code=code), self.assertRaises(ValueError):
                    generate(apk, package, code, version, prior, tag)
