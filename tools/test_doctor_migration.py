import sqlite3
import unittest
from pathlib import Path
ASSETS=Path(__file__).resolve().parents[1]/"app/src/main/assets"
class DoctorMigrationTest(unittest.TestCase):
    def test_upgrade_preserves_session_and_cascades_targets(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("PRAGMA foreign_keys=ON")
            for v in range(1,5):
                db.executescript((ASSETS/f"network_history_v{v}.sql").read_text())
            db.execute("INSERT INTO doctor_session VALUES(1,'a',100,1,-50,5,5,0,0,2,1,'')")
            db.executescript((ASSETS/"network_history_v5.sql").read_text())
            self.assertEqual(1,db.execute("SELECT COUNT(*) FROM doctor_session").fetchone()[0])
            db.execute("INSERT INTO doctor_target VALUES(1,'Google IPv4',3,3,0,0,10,2,3)")
            db.execute("DELETE FROM doctor_session WHERE id=1")
            self.assertEqual(0,db.execute("SELECT COUNT(*) FROM doctor_target").fetchone()[0])
