import sqlite3
import unittest
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"

def migrate(db, start, end):
    for version in range(start, end + 1):
        db.executescript((ASSETS / f"network_history_v{version}.sql").read_text(encoding="utf-8"))

class ReleaseHistoryTests(unittest.TestCase):
    def test_every_upgrade_path_preserves_observations(self):
        for old in range(1, 6):
            with self.subTest(old=old), sqlite3.connect(":memory:") as db:
                db.execute("PRAGMA foreign_keys=ON")
                migrate(db, 1, old)
                db.execute("INSERT INTO scan_session(id,scope,started_at,finished_at,checked_ipv4,planned_ipv4,total_ipv4,observed_ipv4,confirmed_ipv4,observed_ipv6,confirmed_ipv6,partial,truncated_observations) VALUES(1,'a',1,2,1,1,1,1,1,0,0,0,0)")
                db.execute("INSERT INTO device_identity VALUES('id','a',1,2)")
                db.execute("INSERT INTO endpoint_observation(scan_id,family,address,identity_id,observed_at,evidence,confirmed,type_hint) VALUES(1,4,'10.0.0.2','id',2,'TCP_RESPONSE',1,'PC')")
                migrate(db, old+1, 6)
                self.assertEqual([('a','10.0.0.2')], db.execute("SELECT s.scope,e.address FROM endpoint_observation e JOIN scan_session s ON s.id=e.scan_id").fetchall())
                self.assertEqual([], db.execute("PRAGMA foreign_key_check").fetchall())
                self.assertEqual(('ok',), db.execute("PRAGMA integrity_check").fetchone())

    def test_clear_cascades_all_history_families(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("PRAGMA foreign_keys=ON")
            migrate(db, 1, 6)
            db.execute("INSERT INTO network_baseline VALUES('a',1,1,0,'RESPONDED')")
            db.execute("INSERT INTO baseline_endpoint VALUES('a','id','10.0.0.2','')")
            db.execute("INSERT INTO doctor_session VALUES(1,'a',1,0,NULL,0,0,0,0,NULL,NULL,'')")
            db.execute("INSERT INTO doctor_target VALUES(1,'test',0,0,0,0,NULL,NULL,0)")
            db.execute("INSERT INTO tcp_audit VALUES(1,'a',1)")
            db.execute("INSERT INTO tcp_observation VALUES(1,'id','10.0.0.2',22,'OPEN',0)")
            for table in ('tcp_audit','doctor_session','network_baseline','service_check','scan_session','device_identity'):
                db.execute("DELETE FROM "+table)
            for table in ('tcp_observation','doctor_target','baseline_endpoint','endpoint_observation','network_event','service_check'):
                self.assertEqual(0, db.execute("SELECT COUNT(*) FROM "+table).fetchone()[0])
            self.assertEqual([], db.execute("PRAGMA foreign_key_check").fetchall())
