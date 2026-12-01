# LG-11 — 1.0.1 physical feedback

Reported on 1.0.0: IP discovery works; device names/types missing except router; global navigation fails from nested screens; ping and port panels jump.

LG-11.1: global navigation explicitly opens root destinations without restoring nested back stacks. Nearby Wi-Fi and topology back actions pop instead of adding dashboard duplicates. Trade-off: tab-local saved state is not restored. Physical verification required.

Pending: identification pipeline audit, stable diagnostic panels, regression coverage and signed release. No external agent.

LG-11.2A first pass: DNS-SD discovery window 3s plus 1s resolution grace; modern callback limit 16, legacy resolution limited to one outstanding request (excess announcements currently dropped, queue pending). Added RAOP, ADB TLS connect, workstation and printer service discovery. No classification changes. Physical validation pending; reverse DNS and service-name selection remain pending.

LG-11.2A second pass: use a unique sanitized DNS-SD instance label as display-name fallback, without changing hostname or identity. Conflicting/opaque labels fall back to vendor/IP. Added unit tests. Privacy masking of display labels must be verified before release. Legacy queue and reverse DNS pending.

LG-11.2A third pass: legacy DNS-SD uses bounded 64-entry channel and one sequential resolution worker. Worker cancelled at discovery deadline; outstanding platform callbacks may still arrive, and queued requests may remain unresolved. Modern path unchanged. Reverse DNS pending.

LG-11.2A follow-up: mark legacy discovery partial when queued requests remain at deadline. Reverse DNS deferred: current DeviceProbe has no explicit local DNS server selection; do not use unbound canonicalHostName or system resolver for private PTR without a scoped policy. UPnP next.

LG-11.2B first pass: pure LOCATION eligibility policy and regression tests. Accept only literal private IPv4 HTTP URLs matching the SSDP sender, canonical authority, bounded length, no credentials, query or fragment. Transport integration, captured subnet, network binding, redirect prohibition, XML parsing, name selection and physical validation pending. No new network requests or permissions.
