# LG-10A release audit

## LG-10A.1A — network core, first stabilization pass

Baseline 17302f4: CI successful. Serialize snapshot reads and publication to prevent out-of-order refreshes on the same Android Network. Include DNS changes in route invalidation (conservative: inventory is also cleared). Check coroutine cancellation before evidence commit. Guard device history reads by route revision. Runtime concurrency tests remain pending.

Open: review history write/clear coordination, accepted security audit endpoints, longest-prefix IPv6 route validation, background notification settings, privacy and lifecycle. No release or APK.

## LG-10A.1A — second pass

IPv6 verification now considers longest matching route and rejects conflicting best routes, including non-unicast routes on API 33+. Security audit archive and count use accepted endpoints only, captured timestamp, and route check before write. Empty or partial accepted inventory is not marked complete. History clear already shares scanMutex with inventory, security, manual ports and Doctor; database-level read/clear and acknowledgement atomicity remain for LG-10A.1C. Runtime tests pending.

## LG-10A.1B — privacy first pass

Masked text/CSV exports omit free-form hostnames, notes, vendor, OS and nicknames rather than attempting incomplete substitution. Temporary share files have unique names to avoid overwriting previously granted URIs. WatchWorker rereads preferences and checks cancellation before notifying. LockGate reviewed: fail-closed initial state, secure window and lifecycle epoch already present. Remaining: report image/text, settings read failures, UI masking, cache retention, actual biometric lifecycle and export tests. Masking is partial, not anonymization.

## LG-10A.1B — second pass

Text/image report names are generic when masked; image palette aligned, compression failure handled and bitmap recycled after write. Settings getOnce fallback masks identifiers. Lock settings read failure stays locked and displays error instead of indefinite spinner. Manifest explicitly disables backup and cleartext, FileProvider and scan receiver non-exported. Physical biometric, widget and privacy acceptance pending; UI initial settings defaults remain to audit.

## LG-10A.1C — first pass

Reviewed SQL assets v1–v6 and SQLiteOpenHelper upgrade paths. Foreign keys enabled; append/read/clear transactions and synchronized store methods present. Added explicit identity scope assertion inside append transaction, common retention pruning for TCP audit writes and global TCP session cap during prune, explicit service_check deletion on clear. No schema version change. Migration execution, cross-scope regression and acknowledgement consistency tests remain pending. Baselines intentionally retained independently until removal/clear.

## LG-10A.1C — second pass

Added Python SQLite regression coverage for all five upgrade paths to v6, integrity/foreign key checks and clear cascades. CI already discovers test_*.py. Clear acknowledgements before database clear; abort on preference failure. This is intentionally not a cross-store atomic transaction: if SQLite clear fails, acknowledgements may be lost but stale acknowledgements cannot survive successful history clear. Android instrumentation still pending.

## LG-10A.1D — first pass

Remove stale WifiInfo on missing transport info callback; preserve original network token on snapshot failure. Remove redundant per-port full network refresh for manual/security port batches (batch checkpoint remains; repository socket creation independently checks captured Android route and generation). Serialize share file creation and tolerate concurrent directory creation. Socket caps and use/finally cleanup reviewed; blocking connect cancellation remains bounded by connect timeout, not immediate. No measured performance claims; physical profiling pending.

### CI correction

Restore per-port scope checks in NetworkProbeEngine after securityProbeRecordsOpenPortAndChecksNetworkScope failed. Preserve the tested route safety contract; other resource lifecycle fixes remain. Defer route refresh optimization until measured and covered by equivalent safety tests.

## LG-10A.1D — UI lifecycle pass

Use lifecycle-aware flow collection on devices, topology, nearby Wi-Fi and channel analyzer screens. VisibleClock pauses periodic updates below STARTED and refreshes immediately on resume, preserving wall/monotonic clock distinction. Per-row Wi-Fi clocks remain separate; shared clock and physical profiling remain follow-up work. No network probe changes.

### LG-10A.1D final UI pass

Nearby Wi-Fi shares one monotonic clock across lazy inventory cards and RSSI history, plus one wall clock for scan freshness. Pass State rather than its value to avoid clock-driven parent recomposition. Guard duplicate scan launches synchronously. Radar sweep reviewed: already conditional on scanning; background animation behavior still requires device verification. Physical profiling and UI acceptance remain pending.

## LG-10A.1E — diagnostics UI first pass

Utilities: generation guards prevent cancelled requests from overwriting subsequent results; reset on input edit/cancel, route or privacy change. Mask DNS query name in private mode. Utilities and Public IP use lifecycle-aware settings collection with masked initial defaults. Translate diagnostic status labels to Russian. Public IP route invalidation and physical accessibility checks remain pending. LockGate read-error branch verified present; physical biometric validation pending.

### LG-10A.1E second pass

Public IP results are hidden and invalidated on diagnostic route revision change; cancel outstanding lookup, guard late completion, require manual refresh. This is route revision based, not proof that public IP cannot change within a route. Devices, topology and nearby Wi-Fi use masked initial settings until persisted preferences load. Physical permission and VPN transition tests remain pending.

### LG-10A.1E third pass

Extend masked initial preference state to dashboard, device detail, network profiles, security and WoL profiles. Persisted preference remains authoritative. Settings view model initial state intentionally unchanged pending review of write semantics. Device permission denial and accessibility acceptance require physical testing.

### LG-10A.1E final pass

Channel analyzer now gates channel candidates and scan-dependent recommendations on completed, recent (five-minute), permission-granted, error-free snapshots and no active scan. Shared lifecycle wall clock updates snapshot freshness. Duplicate scan launch guarded synchronously; incomplete scan reported even if a prior timestamp exists. Existing observations remain visible for context. Static UI review complete for this pass; physical acceptance and remaining limitations tracked for stabilization.

## LG-10A.2 — stabilization

Preference flow read failures now emit conservative defaults (mask identifiers, disable automatic scans and monitoring), log the fallback and terminate the failed collection; cancellation and fatal errors propagate. A new collection is needed to retry. Added regression tests for persisted values, failure after an emission and cancellation. No dependency or schema upgrades during freeze. Release signing, release variant verification and physical acceptance remain open.
