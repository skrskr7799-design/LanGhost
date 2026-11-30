CREATE TABLE tcp_audit(id INTEGER PRIMARY KEY AUTOINCREMENT,scope TEXT NOT NULL,checked_at INTEGER NOT NULL);
CREATE INDEX tcp_audit_scope ON tcp_audit(scope,checked_at);
CREATE TABLE tcp_observation(audit_id INTEGER NOT NULL REFERENCES tcp_audit(id) ON DELETE CASCADE,identity TEXT NOT NULL,address TEXT NOT NULL,port INTEGER NOT NULL,status TEXT NOT NULL,new_open INTEGER NOT NULL CHECK(new_open IN (0,1)),PRIMARY KEY(audit_id,identity,address,port));
