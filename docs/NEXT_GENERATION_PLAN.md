# LanGhost Next Generation — approved roadmap

Baseline: Phase 7 commit 9059be1429392f2d38ea420f6add1b56b7d4e156. Work on work/lg-next-generation; main unchanged. Retain historical audit and redesign plans. Each increment requires exact-head CI (lint, unit tests, debug/release APK); no merge without explicit approval. Physical Android 8–16, VPN, router, mesh, tablet and accessibility validation separate from CI.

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
LG-01.2: capture route generation for inventory, manual ports and security TCP scans; bind TCP sockets and NetBIOS/HTTP enrichment to captured Android Network; reject old-route publication and clear transient state on route change. Mask known endpoint identifiers in device labels, topology, TXT/CSV and shared reports. Two additional regression tests. CI pending. Still open: general tools, TCP history, WOL and explicit physical interface selection under VPN, nearby Wi-Fi scope, full privacy/free-text audit, persistent logical scope collisions, IP-only identity and real-device validation. Agent implementation not started.
