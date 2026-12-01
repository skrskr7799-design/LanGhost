ALTER TABLE scan_session ADD COLUMN dns_sd_status TEXT NOT NULL DEFAULT 'NOT_REPORTED';
CREATE TABLE network_baseline (
    scope TEXT PRIMARY KEY NOT NULL,
    captured_at INTEGER NOT NULL,
    source_finished_at INTEGER NOT NULL,
    partial INTEGER NOT NULL CHECK(partial IN (0,1)),
    dns_sd_status TEXT NOT NULL
);
CREATE TABLE baseline_endpoint (
    scope TEXT NOT NULL REFERENCES network_baseline(scope) ON DELETE CASCADE,
    identity_id TEXT NOT NULL,
    address TEXT NOT NULL,
    service_types TEXT NOT NULL,
    PRIMARY KEY(scope, identity_id)
);
