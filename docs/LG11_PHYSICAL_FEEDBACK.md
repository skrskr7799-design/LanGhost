# LG-11 — 1.0.1 physical feedback

Reported on 1.0.0: IP discovery works; device names/types missing except router; global navigation fails from nested screens; ping and port panels jump.

LG-11.1: global navigation explicitly opens root destinations without restoring nested back stacks. Nearby Wi-Fi and topology back actions pop instead of adding dashboard duplicates. Trade-off: tab-local saved state is not restored. Physical verification required.

Pending: identification pipeline audit, stable diagnostic panels, regression coverage and signed release. No external agent.

LG-11.2A first pass: DNS-SD discovery window 3s plus 1s resolution grace; modern callback limit 16, legacy resolution limited to one outstanding request (excess announcements currently dropped, queue pending). Added RAOP, ADB TLS connect, workstation and printer service discovery. No classification changes. Physical validation pending; reverse DNS and service-name selection remain pending.

LG-11.2A second pass: use a unique sanitized DNS-SD instance label as display-name fallback, without changing hostname or identity. Conflicting/opaque labels fall back to vendor/IP. Added unit tests. Privacy masking of display labels must be verified before release. Legacy queue and reverse DNS pending.

LG-11.2A third pass: legacy DNS-SD uses bounded 64-entry channel and one sequential resolution worker. Worker cancelled at discovery deadline; outstanding platform callbacks may still arrive, and queued requests may remain unresolved. Modern path unchanged. Reverse DNS pending.

LG-11.2A follow-up: mark legacy discovery partial when queued requests remain at deadline. Reverse DNS deferred: current DeviceProbe has no explicit local DNS server selection; do not use unbound canonicalHostName or system resolver for private PTR without a scoped policy. UPnP next.

LG-11.2B first pass: pure LOCATION eligibility policy and regression tests. Accept only literal private IPv4 HTTP URLs matching the SSDP sender, canonical authority, bounded length, no credentials, query or fragment. Transport integration, captured subnet, network binding, redirect prohibition, XML parsing, name selection and physical validation pending. No new network requests or permissions.

## LG-11.UPDATE — in-app release updater (planned for 1.0.1)

Complete after identification and diagnostic panel fixes, before the final signed release and before external agent development.

- Use the public skrskr7799-design/LanGhost GitHub Releases repository as the sole update source. Stable published releases only; no draft, prerelease, arbitrary URL, embedded access token or telemetry. Check asynchronously at startup (at most once per 24 hours by default), allow disabling automatic checks and manual retry. Offline/rate-limited checks must not affect LAN features.
- Add a localized mobile/tablet update center in Settings, showing installed and available versions, release notes, check status, download progress, cancellation/retry, and an explicit install action. Do not download automatically by default.
- Release pipeline: remove hardcoded APK filename, derive versionName/versionCode from the build, require monotonic versionCode, matching tag and asset names, and publish machine-readable release metadata (package, versionName, versionCode, APK asset, size, SHA-256) alongside the signed APK and SHA256SUMS.txt. Validate metadata and actual signed artifact before publication; reuse the existing signing key.
- Download through HTTPS from fixed GitHub release endpoints with validated redirect destinations, byte/time limits and app-private temporary storage. Verify exact asset size, SHA-256, package com.langhost, newer embedded versionCode and the APK signing identity against the installed trusted signer; reject mismatches and downgrades. Hash alone is not authenticity. Android package installer remains the final signature enforcement boundary.
- Use Android system installation flow (API 26+), request REQUEST_INSTALL_PACKAGES only for the direct-distribution build, explain per-app unknown-source approval, handle denial/cancellation, and never bypass system controls or require root. Keep installed app/data intact; clean up failed/stale downloads. Check current Android distribution/verification requirements before release.
- Unit coverage: release/version selection, malformed metadata, unavailable API, wrong asset/package/version/hash/signer, downgrade, failure and cleanup. Verify release workflow version consistency. Physical acceptance: signed in-place upgrade 1.0.1 -> newer signed test build, preserved settings/device history, denied permission, cancelled install, offline behavior. Do not publish a fake stable update solely for testing.
- Existing v1.0.0 has no updater: users must manually install 1.0.1 once. Existing release signing workflow currently hardcodes LanGhost-1.0.0.apk and Gradle still has versionCode 5 / versionName 1.0.0; adjust as part of release preparation. No code, permission or release changes in this planning commit.

LG-11.2B second pass: added an isolated bounded UTF-8 SAX parser for root-device friendly name, manufacturer, model and device type. Rejects DTD/entity declarations before parsing, denies external entity resolution, limits XML size/depth and rejects ambiguous duplicate root fields; ignores embedded devices and endpoint URLs. Regression tests added. Non-UTF-8 descriptors are intentionally unsupported initially. No network integration yet; physical Android parser validation remains pending.

LG-11.2B third pass: isolated network-bound UPnP description loader and bounded HTTP response framing. Only one validated LOCATION per remote usable host on captured IPv4 subnet, up to 16 hosts, four concurrent requests, 1.2s per request and 5s shared deadline (best effort for blocking socket operations). Direct literal-address HTTP/1.0, no DNS/proxy/redirects, 8 KiB header / 64 KiB body caps, no global cleartext policy change. Chunked/compressed replies intentionally unsupported initially. Unit tests cover target selection and HTTP framing. Not yet connected to SSDP discovery; actual network behavior requires device validation.

LG-11.2B fourth pass: connected SSDP discovery to scoped description loading. Transient eligible LOCATION candidates are deduplicated and drained before enrichment; duplicate LOCATION headers cannot trigger HTTP. Description failures preserve SSDP observations and status; descriptions are prioritized within bounded SSDP evidence, never create new hosts. Scan scope is checked before loading, before each batch and after loading, with cancellation propagated. Regression tests added. UI name selection, cross-source evidence priority, privacy audit and physical verification remain pending.
