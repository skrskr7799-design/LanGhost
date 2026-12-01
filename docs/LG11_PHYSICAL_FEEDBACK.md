# LG-11 — 1.0.1 physical feedback

Reported on 1.0.0: IP discovery works; device names/types missing except router; global navigation fails from nested screens; ping and port panels jump.

LG-11.1: global navigation explicitly opens root destinations without restoring nested back stacks. Nearby Wi-Fi and topology back actions pop instead of adding dashboard duplicates. Trade-off: tab-local saved state is not restored. Physical verification required.

Pending: identification pipeline audit, stable diagnostic panels, regression coverage and signed release. No external agent.

LG-11.2A first pass: DNS-SD discovery window 3s plus 1s resolution grace; modern callback limit 16, legacy resolution limited to one outstanding request (excess announcements currently dropped, queue pending). Added RAOP, ADB TLS connect, workstation and printer service discovery. No classification changes. Physical validation pending; reverse DNS and service-name selection remain pending.
