import unittest
from import_ieee_registry import parse_registry

class RegistryTests(unittest.TestCase):
    def test_quoted_names_and_addresses_not_included(self):
        raw = b'Registry,Assignment,Organization Name,Organization Address\nMA-M,0011223,"Example, Inc.","private address"\n'
        self.assertEqual({"0011223": "Example, Inc."}, parse_registry(raw, "MA-M", 7, 1))

    def test_bad_schema_and_truncated_data(self):
        with self.assertRaises(ValueError):
            parse_registry(b"html", "MA-L", 6, 1)
        with self.assertRaises(ValueError):
            parse_registry(b"Registry,Assignment,Organization Name\nMA-L,001122,Example\n", "MA-L", 6, 2)

    def test_ambiguous_prefix_is_never_reintroduced(self):
        raw = b"Registry,Assignment,Organization Name\nMA-L,001122,A\nMA-L,001122,B\nMA-L,001122,A\nMA-L,001133,C\n"
        conflicts = set()
        self.assertEqual({"001133": "C"}, parse_registry(raw, "MA-L", 6, 1, conflicts))
        self.assertEqual({"001122"}, conflicts)

    def test_conflict_and_wrong_registry(self):
        with self.assertRaises(ValueError):
            parse_registry(b"Registry,Assignment,Organization Name\nMA-L,001122,A\nMA-L,001122,B\n", "MA-L", 6, 1)
        with self.assertRaises(ValueError):
            parse_registry(b"Registry,Assignment,Organization Name\nMA-S,001122,A\n", "MA-L", 6, 1)

if __name__ == "__main__":
    unittest.main()
