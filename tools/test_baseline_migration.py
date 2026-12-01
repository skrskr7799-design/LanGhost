import sqlite3
import unittest
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"

class BaselineMigrationTests(unittest.TestCase):
    def test_baseline_survives_scan_retention_and_cascades_on_delete(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("PRAGMA foreign_keys=ON")
            for version in (1,2):
                db.executescript((ASSETS / f"network_history_v{version}.sql").read_text())
            db.execute("INSERT INTO scan_session VALUES(1,'a',1,2,1,1,1,1,1,0,0,0,0)")
            db.execute("INSERT INTO device_identity VALUES('id','a',1,2)")
            db.execute("INSERT INTO endpoint_observation VALUES(1,4,'10.0.0.2','id',2,'TCP_RESPONSE',1,'PC','_ssh._tcp')")
            db.executescript((ASSETS / "network_history_v3.sql").read_text())
            self.assertEqual("NOT_REPORTED",db.execute("SELECT dns_sd_status FROM scan_session").fetchone()[0])
            db.execute("INSERT INTO network_baseline VALUES('a',3,2,0,'RESPONDED')")
            db.execute("INSERT INTO baseline_endpoint VALUES('a','id','10.0.0.2','_ssh._tcp')")
            db.execute("DELETE FROM scan_session")
            db.execute("DELETE FROM device_identity")
            self.assertEqual(1,db.execute("SELECT COUNT(*) FROM baseline_endpoint").fetchone()[0])
            db.execute("DELETE FROM network_baseline")
            self.assertEqual(0,db.execute("SELECT COUNT(*) FROM baseline_endpoint").fetchone()[0])

    def test_scope_and_identity_uniqueness(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("PRAGMA foreign_keys=ON")
            for version in (1,2,3):
                db.executescript((ASSETS / f"network_history_v{version}.sql").read_text())
            db.execute("INSERT INTO network_baseline VALUES('a',3,2,0,'RESPONDED')")
            db.execute("INSERT INTO network_baseline VALUES('b',3,2,0,'RESPONDED')")
            db.execute("INSERT INTO baseline_endpoint VALUES('a','id','10.0.0.2','')")
            db.execute("INSERT INTO baseline_endpoint VALUES('b','id','10.0.0.3','')")
            with self.assertRaises(sqlite3.IntegrityError):
                db.execute("INSERT INTO baseline_endpoint VALUES('a','id','10.0.0.4','')")
            db.execute("DELETE FROM network_baseline WHERE scope='a'")
            self.assertEqual(('b','10.0.0.3'),db.execute("SELECT scope,address FROM baseline_endpoint").fetchone())
