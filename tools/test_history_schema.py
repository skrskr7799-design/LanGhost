import sqlite3
import unittest
from pathlib import Path

SCHEMA = Path(__file__).resolve().parents[1] / "app/src/main/assets/network_history_v1.sql"

class HistorySchemaTests(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.execute("PRAGMA foreign_keys=ON")
        self.db.executescript(SCHEMA.read_text(encoding="utf-8"))

    def tearDown(self):
        self.db.close()

    def scan(self, scope="a", finished=100):
        return self.db.execute("INSERT INTO scan_session(scope,started_at,finished_at,checked_ipv4,planned_ipv4,total_ipv4,observed_ipv4,confirmed_ipv4,observed_ipv6,confirmed_ipv6,partial,truncated_observations) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",
            (scope,90,finished,4,4,4,2,1,0,0,0,0)).lastrowid

    def test_cascade_and_orphan_cleanup(self):
        scan = self.scan()
        self.db.execute("INSERT INTO device_identity VALUES('id','a',90,100)")
        self.db.execute("INSERT INTO endpoint_observation VALUES(?,4,'192.168.1.2','id',100,'TCP_RESPONSE',1,'PC')",(scan,))
        self.db.execute("DELETE FROM scan_session WHERE id=?",(scan,))
        self.db.execute("DELETE FROM device_identity WHERE NOT EXISTS (SELECT 1 FROM endpoint_observation WHERE identity_id = device_identity.id)")
        self.assertEqual(0,self.db.execute("SELECT COUNT(*) FROM endpoint_observation").fetchone()[0])
        self.assertEqual(0,self.db.execute("SELECT COUNT(*) FROM device_identity").fetchone()[0])

    def test_duplicate_endpoint_and_missing_parent_rejected(self):
        scan = self.scan()
        row = (scan,4,"192.168.1.3",None,100,"ARP_OBSERVATION",0,"UNKNOWN")
        self.db.execute("INSERT INTO endpoint_observation VALUES(?,?,?,?,?,?,?,?)",row)
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("INSERT INTO endpoint_observation VALUES(?,?,?,?,?,?,?,?)",row)
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("INSERT INTO endpoint_observation VALUES(?,?,?,?,?,?,?,?)",(999,*row[1:]))

    def test_transaction_rollback_and_retention(self):
        self.db.commit()
        with self.assertRaises(sqlite3.IntegrityError):
            with self.db:
                scan = self.scan()
                self.db.execute("INSERT INTO endpoint_observation VALUES(?,9,'bad',NULL,100,'UNKNOWN',0,'UNKNOWN')",(scan,))
        self.assertEqual(0,self.db.execute("SELECT COUNT(*) FROM scan_session").fetchone()[0])
        for i in range(260):
            self.scan("a" if i % 2 else "b", 100+i)
        self.db.execute("DELETE FROM scan_session WHERE id NOT IN (SELECT id FROM scan_session ORDER BY finished_at DESC,id DESC LIMIT 256)")
        self.assertEqual(256,self.db.execute("SELECT COUNT(*) FROM scan_session").fetchone()[0])
        self.assertEqual(128,self.db.execute("SELECT COUNT(*) FROM scan_session WHERE scope=?",("a",)).fetchone()[0])

if __name__ == "__main__":
    unittest.main()
