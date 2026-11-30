import sqlite3
import unittest
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets"

class HistoryMigrationTests(unittest.TestCase):
    def test_v1_migration_preserves_data_and_cascades(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("PRAGMA foreign_keys=ON")
            db.executescript((ASSETS / "network_history_v1.sql").read_text())
            db.execute("INSERT INTO scan_session VALUES(1,'a',1,2,1,1,1,1,1,0,0,0,0)")
            db.execute("INSERT INTO device_identity VALUES('id','a',1,2)")
            db.execute("INSERT INTO endpoint_observation VALUES(1,4,'10.0.0.2','id',2,'TCP_RESPONSE',1,'PC')")
            db.executescript((ASSETS / "network_history_v2.sql").read_text())
            self.assertEqual(("10.0.0.2",""),db.execute("SELECT address,service_types FROM endpoint_observation").fetchone())
            db.execute("INSERT INTO network_event VALUES(1,'id','NEW_CONFIRMED',NULL,'10.0.0.2')")
            db.execute("INSERT INTO service_check(scope,identity_id,address,checked_at,open_ports) VALUES('a','id','10.0.0.2',2,'22,443')")
            db.execute("DELETE FROM scan_session")
            db.execute("DELETE FROM device_identity")
            for table in ("endpoint_observation","network_event","service_check"):
                self.assertEqual(0,db.execute("SELECT COUNT(*) FROM "+table).fetchone()[0])

    def test_unknown_event_and_missing_identity_rejected(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("PRAGMA foreign_keys=ON")
            db.executescript((ASSETS / "network_history_v1.sql").read_text())
            db.executescript((ASSETS / "network_history_v2.sql").read_text())
            db.execute("INSERT INTO scan_session VALUES(1,'a',1,2,1,1,1,1,1,0,0,0,0)")
            db.execute("INSERT INTO device_identity VALUES('id','a',1,2)")
            with self.assertRaises(sqlite3.IntegrityError):
                db.execute("INSERT INTO network_event VALUES(1,'id','OFFLINE',NULL,'10.0.0.2')")
            with self.assertRaises(sqlite3.IntegrityError):
                db.execute("INSERT INTO service_check(scope,identity_id,address,checked_at,open_ports) VALUES('a','missing','10.0.0.2',2,'')")

    def test_v6_preserves_v5_and_isolates_tcp_history(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("PRAGMA foreign_keys=ON")
            for version in range(1,6):
                db.executescript((ASSETS / f"network_history_v{version}.sql").read_text())
            db.execute("INSERT INTO device_identity VALUES('id','a',1,2)")
            db.executescript((ASSETS / "network_history_v6.sql").read_text())
            self.assertEqual(('id',),db.execute("SELECT id FROM device_identity").fetchone())
            for scope in ('a','b'):
                audit = db.execute("INSERT INTO tcp_audit(scope,checked_at) VALUES(?,100)",(scope,)).lastrowid
                db.execute("INSERT INTO tcp_observation VALUES(?,?,?,?,?,?)",(audit,'id','10.0.0.2',22,'OPEN',1))
            query = "SELECT o.port FROM tcp_observation o JOIN tcp_audit a ON a.id=o.audit_id WHERE a.scope=? AND o.new_open=1"
            self.assertEqual([(22,)],db.execute(query,('a',)).fetchall())
            self.assertEqual([],db.execute(query,('c',)).fetchall())
            db.execute("DELETE FROM tcp_audit WHERE scope='a'")
            self.assertEqual(1,db.execute("SELECT COUNT(*) FROM tcp_observation").fetchone()[0])
            with self.assertRaises(sqlite3.IntegrityError):
                db.execute("INSERT INTO tcp_observation VALUES(999,'id','10.0.0.2',22,'OPEN',1)")

    def test_v6_retention_cascades(self):
        with sqlite3.connect(":memory:") as db:
            db.execute("PRAGMA foreign_keys=ON")
            for version in range(1,7):
                db.executescript((ASSETS / f"network_history_v{version}.sql").read_text())
            for at in range(70):
                audit = db.execute("INSERT INTO tcp_audit(scope,checked_at) VALUES('a',?)",(at,)).lastrowid
                db.execute("INSERT INTO tcp_observation VALUES(?,?,?,?,?,?)",(audit,'id','10.0.0.2',22,'CLOSED',0))
            db.execute("DELETE FROM tcp_audit WHERE id NOT IN (SELECT id FROM tcp_audit ORDER BY checked_at DESC,id DESC LIMIT 64)")
            self.assertEqual(64,db.execute("SELECT COUNT(*) FROM tcp_observation").fetchone()[0])
            db.execute("DELETE FROM tcp_audit WHERE checked_at < 60")
            self.assertEqual(10,db.execute("SELECT COUNT(*) FROM tcp_observation").fetchone()[0])
