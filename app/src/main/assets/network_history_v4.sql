CREATE TABLE doctor_session (
 id INTEGER PRIMARY KEY,
 scope TEXT NOT NULL,
 checked_at INTEGER NOT NULL,
 external_enabled INTEGER NOT NULL CHECK(external_enabled IN (0,1)),
 signal_dbm INTEGER,
 gateway_attempted INTEGER NOT NULL,
 gateway_responses INTEGER NOT NULL,
 gateway_timeouts INTEGER NOT NULL,
 gateway_unavailable INTEGER NOT NULL,
 gateway_median_ms INTEGER,
 gateway_spread_ms INTEGER,
 findings TEXT NOT NULL
);
CREATE INDEX doctor_scope_time ON doctor_session(scope,checked_at DESC);
