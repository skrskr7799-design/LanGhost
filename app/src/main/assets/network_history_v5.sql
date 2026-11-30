CREATE TABLE doctor_target (
 session_id INTEGER NOT NULL REFERENCES doctor_session(id) ON DELETE CASCADE,
 target TEXT NOT NULL,
 attempted INTEGER NOT NULL,
 responses INTEGER NOT NULL,
 timeouts INTEGER NOT NULL,
 unavailable INTEGER NOT NULL,
 median_ms INTEGER,
 spread_ms INTEGER,
 opened INTEGER NOT NULL,
 PRIMARY KEY(session_id,target)
);
