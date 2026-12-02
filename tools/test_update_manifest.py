import unittest
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1] / "app/src"
ANDROID = "{http://schemas.android.com/apk/res/android}"


class UpdateManifestTests(unittest.TestCase):
    def test_install_permission_only_in_release_overlay(self):
        main = ET.parse(ROOT / "main/AndroidManifest.xml").getroot()
        release = ET.parse(ROOT / "release/AndroidManifest.xml").getroot()
        permission = "android.permission.REQUEST_INSTALL_PACKAGES"
        self.assertNotIn(permission, [p.get(ANDROID + "name") for p in main.findall("uses-permission")])
        self.assertIn(permission, [p.get(ANDROID + "name") for p in release.findall("uses-permission")])

    def test_update_provider_is_private_and_narrow(self):
        release = ET.parse(ROOT / "release/AndroidManifest.xml").getroot()
        provider = release.find("application/provider")
        self.assertEqual("false", provider.get(ANDROID + "exported"))
        self.assertEqual("true", provider.get(ANDROID + "grantUriPermissions"))
        paths = ET.parse(ROOT / "release/res/xml/update_file_paths.xml").getroot()
        self.assertEqual(1, len(paths))
        self.assertEqual("cache-path", paths[0].tag)
        self.assertEqual("update_staging/", paths[0].get("path"))
