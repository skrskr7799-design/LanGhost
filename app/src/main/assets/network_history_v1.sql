CREATE TABLE scan_session (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    scope TEXT NOT NULL,
    started_at INTEGER NOT NULL,
    finished_at INTEGER NOT NULL,
    checked_ipv4 INTEGER NOT NULL,
    planned_ipv4 INTEGER NOT NULL,
    total_ipv4 INTEGER NOT NULL,
    observed_ipv4 INTEGER NOT NULL,
    confirmed_ipv4 INTEGER NOT NULL,
    observed_ipv6 INTEGER NOT NULL,
    confirmed_ipv6 INTEGER NOT NULL,
    partial INTEGER NOT NULL CHECK(partial IN (0, 1)),
    truncated_observations INTEGER NOT NULL CHECK(truncated_observations IN (0, 1))
);
CREATE INDEX scan_scope_time ON scan_session(scope, finished_at DESC, id DESC);
CREATE INDEX scan_time ON scan_session(finished_at, id);
CREATE TABLE device_identity (
    id TEXT PRIMARY KEY NOT NULL,
    scope TEXT NOT NULL,
    first_seen INTEGER NOT NULL,
    last_seen INTEGER NOT NULL
);
CREATE INDEX identity_scope ON device_identity(scope);
CREATE TABLE endpoint_observation (
    scan_id INTEGER NOT NULL REFERENCES scan_session(id) ON DELETE CASCADE,
    family INTEGER NOT NULL CHECK(family IN (4, 6)),
    address TEXT NOT NULL,
    identity_id TEXT REFERENCES device_identity(id),
    observed_at INTEGER NOT NULL,
    evidence TEXT NOT NULL,
    confirmed INTEGER NOT NULL CHECK(confirmed IN (0, 1)),
    type_hint TEXT NOT NULL,
    PRIMARY KEY(scan_id, family, address)
);
CREATE INDEX observation_identity ON endpoint_observation(identity_id, observed_at);
