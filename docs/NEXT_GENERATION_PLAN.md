# LanGhost Next Generation — approved roadmap

Baseline: Phase 7 commit 9059be1429392f2d38ea420f6add1b56b7d4e156. Work on work/lg-next-generation; main unchanged. Retain historical audit and redesign plans. Each increment requires exact-head fast CI (debug lint, compilation via debug unit-test tasks, unit tests); APK packaging is manual during development; full release lint, tests, release APK, signing and artifact verification are required at LG-10; no merge without explicit approval. Physical Android 8–16, VPN, router, mesh, tablet and accessibility validation separate from CI.

## LG-01 — Critical fixes (in progress)
- [x] Source changes: never reuse cached MAC by IP; restrict inheritance to matching scoped identity; clear endpoint evidence on IP change; suppress cached conflicting IP owner in current inventory; update type/confidence/signals together. Three regression tests added; exact-head CI 46290365208 passed.
- [ ] Separate provisional IP observations from durable identity, explicit confirmation of ambiguous merges, safe legacy migration, stale ARP and rotating MAC.
- [ ] Bind local discovery/diagnostic sockets and DNS to selected Android Network; fail closed on route changes; distinguish logical network and interface.
- [ ] Resolve same SSID/gateway/subnet collisions without breaking roaming; privacy-safe display names, topology/export/report/clipboard; app-lock and recent-task lifecycle.
- [ ] Atomic scan outcomes, persistence/retention, concurrent user edits, watch baseline and notifications.

## LG-02 — Discovery Engine 2.0
Bounded IPv4, IPv6 neighbor/mDNS discovery (never brute-force /64), interface selection, source progress, cancellation, freshness, resource budgets and real LAN fixtures.

## LG-03 — Device Intelligence
Offline IEEE MA-L/MA-M/MA-S longest-prefix lookup, provenance and redistribution review, reproducible database updates. Combine DNS-SD/SSDP, hostname, ports, HTTP/TLS and agent observations. Explainable heuristic confidence, conflicts and unknown; locally administered MAC is not proof of randomization.

## LG-04 — Data architecture
Separate durable identity, endpoints, observations, notes and network baselines; transactional local history, retention, deletion, safe migrations, timeline and comparison. Preserve user notes independently of scan history.

## LG-05 — Network Doctor
Gateway, DNS, external connectivity, TCP/TLS timing, Wi-Fi signal, optional throughput. Clearly distinguish measured facts and probable causes; no TCP-as-ICMP loss; explicit external request disclosure.

## LG-06 — Security / Network Drift
Fresh scoped evidence, device/service/gateway/DNS changes, actionable findings, no vulnerability claim solely from open ports; background notification deduplication.

## LG-07 — Wi-Fi Intelligence
Channel width, center frequency, band, DFS and regulatory limitations; signal history, roaming, observed overlap estimates (not actual utilization without telemetry). Android throttling and permissions, optional agent radio sensor.

## LG-08 — Premium UI/UX
Graphite/arctic-blue/cyan identity, design tokens, compact inventory, evidence-centric dossiers, diagnostics, timeline, security findings, pan/zoom clustered logical map with search and accessible list; phone/tablet/landscape, RU/EN resources, Compose tests and screenshot matrix. No fabricated live data or physical links.

## LG-09 — Optional LanGhost Agent (Linux / Docker / CasaOS)
Standalone Android remains functional. Proposed Go service, explicit authorized interface/subnet allowlists, rate budgets, authenticated pairing, verified TLS, scoped roles, revocation, bounded retention, no mandatory cloud. Versioned capability API, source/interface/time/scope/freshness for observations; no merging networks by IP alone.
- LAN: ARP/NDP tables, bounded IPv4/IPv6 discovery, DNS-SD/SSDP, service evidence, 24/7 monitoring; multiple configured interfaces/VLANs, subject to routing and permissions. No arbitrary remote shell.
- Wi-Fi: optional compatible dedicated adapter with Linux driver/firmware and host access. Observe broadcast SSID/BSSID, RSSI, channel, width, security capabilities and time trends. No joining neighboring networks, tracking their clients, interception, credentials or disruption. Ethernet-only agents report unsupported; avoid disturbing host uplink; region and adapter limits explicit.
- Router: optional authenticated read-only MikroTik connector first: DHCP leases, neighbors, interfaces and available AP/client statistics on authorized own network. No router modifications or credentials in logs; capability depends on model/version.
- Deploy: generated Compose, least privilege, separate sensor helper if needed, no default privileged container or public listener. Test pairing/revocation, scope, unavailable Wi-Fi and router errors.

## LG-10 — Release engineering
Dependency/license audit, reproducible CI, signing, Android compatibility, accessibility, privacy policy, release notes, physical-network tests, performance/battery budgets. Publish only after approval.

## Current checkpoint
LG-01.2: capture route generation for inventory, manual ports and security TCP scans; bind TCP sockets and NetBIOS/HTTP enrichment to captured Android Network; reject old-route publication and clear transient state on route change. Mask known endpoint identifiers in device labels, topology, TXT/CSV and shared reports. Two additional regression tests. Exact-head CI 46345549499 passed. Still open: general tools, TCP history, WOL and explicit physical interface selection under VPN, nearby Wi-Fi scope, full privacy/free-text audit, persistent logical scope collisions, IP-only identity and real-device validation. Agent implementation not started.

## LG-01.3 — observation history and monitoring (CI passed: 46347111177)
- AP-specific scope for visible BSSID, with no automatic migration from ambiguous old keys; AP roaming may split inventory until trusted grouping is implemented. Redacted BSSID/Ethernet still use weak logical scope; no persistent TCP history or new-device alert on those weak scopes.
- TCP history keys are hashed from scope, BSSID, MAC and endpoint; IP-only or weak scope observations use temporary session history. Old IP-only history is not imported and remains subject to existing retention.
- TCP history checks use captured route and validate the observed endpoint. Detail refresh does not silently bind to a replacement at the same IP.
- Discovery returns an explicit completed result; watch/widget skip incomplete scans, first known AP scan establishes baseline, alerts only newly confirmed MAC-bearing devices. Batch persistence before publication preserves existing user customizations and protects authored records from automatic eviction.
- Six regression tests added. No physical-device validation. IP-only customization semantics, explicit trusted network grouping/migration, general diagnostics and WOL, full privacy and app-lock audit remain open.

## LG-01.4 — diagnostics, WoL and provisional identity (fast CI passed: 46350735111 after fixture correction)
- DNS and TCP utility use captured default Android Network, including VPN, with route revalidation. No silent VPN bypass. WoL binds UDP to local non-VPN network and restricts target to its directed broadcast; device-created profiles include scope; legacy/manual profiles are explicitly initiated and limited to current local subnet.
- IP-only observations no longer restore persistent customization or cached evidence, and durable notes/favorites/watch require visible AP and MAC; old authored data is retained, not silently migrated. This is a conservative limitation on Ethernet/redacted Wi-Fi; trusted grouping and migration UI remain future work.
- Manual and security scan attachment checks observation freshness for IP-only targets; disable concurrent customization controls during saves.
- App starts FLAG_SECURE until lock setting loads; locked mode disallows screenshots/recents capture while active, relocks on stop, invalidates stale authentication callbacks. Device-credential fallback and lifecycle behavior need physical Android testing.
- Five added regression tests, one updated test. Remaining: explicit trusted identity/migration, physical interface selection and real-device tests, privacy of arbitrary free text, external/browser actions and other diagnostics. Do not claim all LG-01 closed until reviewed.

## CI policy update and LG-01.4 regression follow-up
- CI 46350116692: lint passed; 221 tests executed, one failed (matchingMacAtNewIpKeepsIdentityButNotEndpointEvidence); APK steps skipped. The fixture still expected cache-based restoration after saved customization became authoritative. Update fixture to supply persisted data, retain endpoint-clearing assertions, and add a regression ensuring cleared saved notes/favorites/watch cannot reappear from cache.
- Android CI now runs lint and unit tests in one Gradle invocation, uploads verification reports, and does not package APKs. Separate manual APK build retains debug and unsigned release artifacts; existing tag-triggered release workflow remains unchanged. Manual workflow dispatch may require workflow registration on the default branch. No release/tag or merge authorized at this stage.
- Final release must be installable and signed with an approved release key; current Gradle release configuration does not configure signing. Signing and physical validation are LG-10 gates. Build on demand if packaging/resources/dependency changes warrant an intermediate check. Fast CI does not validate release packaging.

## LG-02.1 — discovery scheduling and honest coverage (CI passed: 46353542996)
- Start DNS-SD and SSDP concurrently with TCP; ARP refresh remains after TCP, reachability remains fallback. Keep same host and socket concurrency bounds. Prioritize gateway and known in-subnet neighbors before nearby address expansion.
- Distinguish positive TCP evidence (including refusal), timeout/no response and unavailable route/invalid probes. Count unique completed host checks plus local interface; expose planned addresses, actual TCP-checked addresses, unavailable targets and host-level attempts. A failed retry does not erase an earlier completed check. Queue time does not consume TCP connect timeout; total scan duration may increase under contention, no measured speed claim.
- Preserve scoped cancellation and bounded scheduling; cancelled child completion cannot suspend on reporting. Eight regression tests. IPv6, active interface selection, progress/cancel UI, full runtime performance and actual socket counts remain later work. LG-01 trusted migration and physical validation remain open.

## LG-02.2 — IPv6 observation foundation (CI passed: 46354417090)
- Current default Android interface now exposes transport, IPv6 addresses/prefix lengths, default gateways and DNS. Listen to link-property changes and invalidate scan evidence when interface/transport or IPv6 address/gateway set changes.
- IPv6-only Wi-Fi/Ethernet can run scoped DNS-SD; no IPv4 enumeration for absent IPv4. API 33+ network-scoped DNS-SD accepts IPv6; older unscoped callbacks still IPv4-only. VPN is not bypassed and cannot trigger LAN scanning.
- Separate IPv6 observation summary, bounded to 256 distinct in-prefix advertised endpoints; reject local/gateway/multicast/loopback/out-of-prefix addresses and foreign interface zones. Preserve link-local interface scope and sanitized service evidence. Dashboard shows observations separately; no IPv6 device-count claim or automatic IPv4 correlation.
- Six regression tests. No active IPv6 TCP scan, NDP extraction, persistent dual-stack identity or explicit interface selection yet. IPv6 source status is scoped DNS-SD only, not comprehensive neighbor discovery. Physical IPv6-only/dual-stack/VPN tests pending; temporary IPv6 address changes may conservatively invalidate current scans.

## LG-02.3 — scan lifecycle, progress and resource isolation (CI passed: 46355491016)
- Track a single inventory scan owner with explicit preparation, TCP first/retry pass, supplemental, enrichment, finalization and terminal stages; real per-stage task counts, no fake overall percentage or ETA. Dashboard cancel and devices toolbar cancel operate on the shared scan, including worker-initiated inventory. Late updates cannot revive cancelled sessions; finalization is not user-cancellable.
- Preserve completed inventory/coverage/security evidence while refreshing; invalidate security results on a successfully published new inventory, discard old network data on route changes. Save known IDs only after publication; persistence failure may leave a published inventory with FAILED status, pending transactional redesign in LG-04.
- Serialize manual ports, inventory and security audits via existing shared mutex; move route capture onto IO; reduce discovery socket fanout to 64, index cached devices by IP once per scan. Worker cancellation propagates if the worker itself is cancelled.
- Four new regression tests. Runtime performance, cancellation latency (bounded blocking connects), explicit interface picker, NDP and IPv6 TCP checks remain open. No release APK during development.

## LG-02.4 / LG-03.1 — scoped IPv6 confirmation and protocol-aware classification (CI passed: 46357174936)
- Verify at most 64 previously observed IPv6 endpoints, at most eight hosts concurrently, via captured Android Network and actual on-link route; link-local addresses require correct interface scope/index. No prefix enumeration, DNS lookup, automatic merging, or VPN bypass. Distinguish TCP response (open/refused), timeout, unavailable and not attempted; expose progress and results. NDP unavailable on many Android devices; NDP/explicit physical interface selection remain open, agent integration planned.
- DeviceTypeClassifier incorporates bounded DNS-SD/SSDP type/model hints. Deduplicate per source/type, cap single-family confidence, avoid generic hostname substring matches, maintain contradiction margin. No manufacturer verification from self-reported metadata. Recompute from current evidence on discovery and manual port/enrichment updates. Display heuristic score, protocol labels and locally administered MAC wording.
- Ten new tests; physical IPv6 route behavior, OUI registry import, OS confidence calibration, richer classification, durable dual-stack identity and agent NDP remain pending. No APK build, no main merge.

## LG-03.2 — registry and platform inference (CI passed: 46373601437)
- Add offline longest-prefix MAC lookup for MA-L /24, MA-M /28 and MA-S /36. Reject local-administered, multicast, zero, malformed and unknown MACs. Preserve a small legacy fallback for local development without an asset. MAC registrant is not a verified device manufacturer; no runtime MAC lookup requests.
- Original importer reads official IEEE CSVs with bounded downloads, schema/registry/minimum-row checks, conflict rejection and SHA256 provenance. Build-only workflows generate the full TSV and manifest and retain both with APK artifacts; ordinary CI runs synthetic importer tests only. No full snapshot is checked in yet; actual upstream download, packaged asset and release signing must be verified in LG-10. To reproduce a release retain the exact generated TSV/manifest and source CSVs if required; use local input mode for reviewed snapshot.
- Replace vendor/port-only OS guesses with explicit hostname/HTTP/UPnP hints and reject conflicting platform hints; virtual adapter hints are not guest OS detection. Recompute after manual and inventory enrichment. Expand DNS-SD service types and server/router fingerprints. UI identifies MAC registrant and platform evidence.
- Eight new Kotlin tests and three Python tests (existing RDP-only assertion updated). Physical validation and calibration, richer OS fingerprinting, NDP and dual-stack correlation remain open.

## LG-04.1 — transactional local observation archive (CI passed: 46375631950)
- Private SQLiteOpenHelper schema v1, scan sessions, scoped MAC identity tokens, independent IPv4/IPv6 endpoint observations. Foreign keys and transactions, no destructive upgrade. Store only fresh observations from a published scan, never retained cache or user notes; no automatic IP-only or dual-stack identity merge. Only known Wi-Fi AP scopes are persisted, weak Ethernet/redacted/VPN scopes remain session-only.
- Retention 30 days, 256 scans globally, 2048 endpoint observations per scan; prune on reads and writes, cascade and remove orphan identities. Dashboard lists last eight scans for current trusted network, offers confirmed clear-all archive action (settings, customizations, ping history and watch baseline remain untouched). Local app storage, no cloud. Secure-delete requested but not forensic erasure.
- Five new Kotlin policy tests and three real SQLite schema tests via Python; Android runtime SQLite instrumentation and migration tests pending. Archive follows successful in-memory publication; DataStore watch baseline/customization and SQLite are not yet one transaction, archive failure is isolated from current scan. Full historical per-device timeline, actual port observations, persisted change events, trusted scope grouping and migration of baseline remain LG-04 follow-up. No APK or main merge.

## LG-04.2 — historical events and device timeline (CI passed: 46377714397)
- Non-destructive SQLite v1→v2 migration, retained observations get empty protocol tokens. Persist only validated DNS-SD type tokens, no service names or raw TXT/URLs. Transactional events for newly confirmed scoped MAC token after a baseline and unambiguous confirmed address change between consecutive retained scans. No disappearance/offline assertions; first retained scan is baseline. Retention means a forgotten token can be new again.
- Device timeline scoped to current trusted Wi-Fi identity, separate observations, events, manual TCP check snapshots of positive open ports only. Cap service checks at 256 globally / 30 days; cascade if associated identity expires. No closure claims, no IP-only or IPv6 automatic identity linkage. Mask addresses in history UI. Archive events are separate from existing DataStore notification baseline.
- Five Kotlin tests and two SQLite migration tests. Runtime Android migration, port-level uncertainty, durable watch baseline, richer service drift, and full transactional publication remain follow-up. No APK or main merge.

## LG-04.3 — persistent user baselines and conservative drift comparison (CI passed: 46381655043)
- SQLite v3 additive migration; separate user-selected baselines survive rolling scan retention. At most 16 scopes, one baseline per scope, replace/remove explicitly; clear history also removes baselines. Require last published and archived scan within 15 minutes with at least one unambiguous confirmed MAC token; partial baselines explicitly labelled.
- Compare latest retained scan with baseline: confirmed outside baseline, address changed, additional positive DNS-SD announcements on same address when both source statuses are usable, and not reconfirmed (never offline). No inferred service closure or absence. Cap displayed differences; no alerts yet. Preserve older scan rows; missing pre-v3 DNS status disables service comparison.
- Five Kotlin policy and two SQLite migration tests. Runtime migrations and scope grouping, persistent notification integration, per-port certainty and comprehensive device identity remain follow-up. No APK build or main merge.

## LG-05.1 — Network Doctor layered diagnostics (CI passed: 46383532250)
- User-initiated local gateway TCP/443 samples (including explicit refusal), Wi-Fi RSSI/PHY and Android validation/captive-portal hints. External opt-in numeric TCP endpoints, bounded Android DnsResolver for two example domains (API 29+), certificate/hostname-validated TLS handshake to example.com, no HTTP payload. Never bypass captured VPN/default route. Check route at each stage; route revision invalidates result; shared scan mutex.
- Pure evidence rules distinguish weak Wi-Fi, mixed gateway results, unconfirmed gateway/external paths, possible DNS/TLS issue, captive portal and confirmed tested paths. No ICMP loss, actual throughput, provider outage or port closure assertions. Local-only mode sends no additional external checks; Android's own validation is separate. On API 26–28 bounded DNS/TLS tests unavailable. Fixed targets can be blocked; no hard diagnosis based on one endpoint.
- Network Doctor panel inside existing diagnostics screen, explicit opt-in, stage progress/cancel and recommendations. Seven policy tests. Physical Android tests, repeated latency statistics, diagnostic history, configurable targets/throughput and detailed Wi-Fi correlation follow. No APK build or main merge.

## LG-05.2 — repeated TCP samples and diagnostic history (CI pending)
- Five gateway samples and three per applicable external numeric target, 150 ms spacing. Median and range of responding TCP samples only; timeout/unavailable counts separate. No pooled latency across external destinations or ICMP loss claims.
- SQLite v4 additive migration; retain scoped diagnostic summaries for trusted Wi-Fi only, 30 days / 256 global rows, display latest 12. No raw external addresses, DNS answers or certificates stored. Clear history removes diagnostic rows. Archive failure does not invalidate live result. VPN/weak scope history intentionally unavailable.
- Four statistics unit tests. Historical summary currently stores gateway statistics, RSSI, mode and finding codes only, not external per-target time series. Android runtime testing and actual throughput remain follow-up.

## LG-05.3 — correlated diagnostic focus and target history (CI pending)
- Prioritize portal, DNS, TLS, combined weak RSSI/mixed gateway responses, divergent external targets and external path checks; hypotheses only. No provider outage attribution. SQLite v5 stores bounded per-target TCP summaries with cascade retention, old sessions preserved. Six policy tests and one migration test. Physical tests, throughput and agent correlation remain open. No APK or main merge.

## LG-06.1 — evidence-first security findings (CI pending)
- Replace security screen score dial with severity counts, keep legacy score API for compatibility. Explicit evidence and limits for TCP findings; no internet exposure or vulnerability claims. Stale audit counts suppressed, exact SSID comparison and valid BSSID requirement, privacy formatting of finding details. Generic ConnectException no longer implies closed port; regression test. Baseline integration and service drift follow. No APK or main merge.

## LG-06.2 — scoped Network Drift panel
- Security screen reads current baseline comparison with route revision, freshness and archive failure guards. New confirmed MAC token outside baseline merits review; address change and non-reconfirmation are informational. DNS-SD archive now uses fresh discovery evidence instead of enrichment cache; historical rows may contain cached tokens. Per-source address filtering. Four policy tests. Trust acknowledgements and TCP drift remain open.

## Revised release sequence (approved)
Finish LG-06, LG-07, LG-08, then LG-10A standalone Android stabilization, signing and release candidate; user physical testing before LG-09 agent design discussion. LG-10B integration release later. No agent implementation before standalone release.

## LG-06.3A — scoped device acknowledgement
Explicit reversible acknowledgement of a baseline MAC token, scoped local storage, maximum 16 scopes / 256 tokens per scope, cleared with history. No suppression of other findings. TCP drift remains next increment.

## LG-06.3B — TCP audit history
SQLite v6 retains dedicated audit outcomes and explicit CLOSED→OPEN transitions for same scoped MAC token, address and port in consecutive audits. Bounded to 64 sessions and 30-day query window; no vulnerability attribution. UI history independent of acknowledgement. No agent or APK.

## LG-06.4 — release hardening
Dedicated TCP audit targets must be positively confirmed in the latest inventory; no retained stale endpoint targets. Empty audits not archived. TCP history pruned on general history maintenance, bounded per session. SQLite v1–v6 migration, scope and cascade tests. Physical Android migration, route races and MAC spoofing limitations remain release validation items.

## LG-07.1 — width-aware spectral estimate
Android scan width and center frequencies, 20/40/80/160/320 and noncontiguous 80+80, conservative primary-only fallback, 20 MHz candidate overlap, no measured airtime or regulatory recommendation. Three regression tests. UI redesign deferred to LG-08 discussion.

## LG-07.2 — Wi-Fi environment metadata
ScanResult monotonic observation timestamp, Android API 30+ advertised Wi-Fi standard, positive PMF/WPS markers, width and center frequencies exposed in existing cards. Missing markers do not prove disabled security. Per-row age refreshed every 15 seconds. Two policy tests; physical device validation pending. Full redesign deferred.

## LG-07.3 — session RSSI history
Current trusted AP only, fresh updated manual scans, monotonic timestamps, duplicate rejection, 120 samples / 30 minutes in memory, median and range after three observations. No background scanning or persistent neighbor tracking. UI chart and two policy tests. Full redesign deferred.

## LG-07.4 — evidence-based Wi-Fi recommendations
Fresh per-observation data for channel analysis; cached fallback no longer marks latest scan complete. Current AP only security/signal advice, neighbor-only candidate comparison, no automatic router changes. Three policy tests. Physical validation and UI redesign remain. Stop before LG-08 for user design discussion.
