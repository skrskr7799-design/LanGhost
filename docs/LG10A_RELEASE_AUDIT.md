# LG-10A release audit

## LG-10A.1A — network core, first stabilization pass

Baseline 17302f4: CI successful. Serialize snapshot reads and publication to prevent out-of-order refreshes on the same Android Network. Include DNS changes in route invalidation (conservative: inventory is also cleared). Check coroutine cancellation before evidence commit. Guard device history reads by route revision. Runtime concurrency tests remain pending.

Open: review history write/clear coordination, accepted security audit endpoints, longest-prefix IPv6 route validation, background notification settings, privacy and lifecycle. No release or APK.
