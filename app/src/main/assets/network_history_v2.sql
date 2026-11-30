ALTER TABLE endpoint_observation ADD COLUMN service_types TEXT NOT NULL DEFAULT '';
CREATE TABLE network_event (
    scan_id INTEGER NOT NULL REFERENCES scan_session(id) ON DELETE CASCADE,
    identity_id TEXT NOT NULL REFERENCES device_identity(id) ON DELETE CASCADE,
    kind TEXT NOT NULL CHECK(kind IN ('NEW_CONFIRMED','ADDRESS_CHANGED')),
    previous_address TEXT,
    address TEXT NOT NULL,
    PRIMARY KEY(scan_id, identity_id, kind)
);
CREATE INDEX event_identity ON network_event(identity_id, scan_id);
CREATE TABLE service_check (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    scope TEXT NOT NULL,
    identity_id TEXT NOT NULL REFERENCES device_identity(id) ON DELETE CASCADE,
    address TEXT NOT NULL,
    checked_at INTEGER NOT NULL,
    open_ports TEXT NOT NULL
);
CREATE INDEX service_identity_time ON service_check(identity_id, checked_at DESC, id DESC);
CREATE INDEX service_time ON service_check(checked_at, id);
