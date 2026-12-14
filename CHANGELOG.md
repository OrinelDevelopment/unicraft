# Changelog

## 1.1.0 · 14 December 2026

- Established a local Git baseline from the working 1.0 capture experiment. LIVE_CAPTURE.md records the original single-window investigation.
- Embedded the host macOS library in the client resources. A standalone JVM loaded the JAR and returned ABI 2.
- ABI 3 adds six independent capture slots, explicit discovery, frame caps, transparent RGBA and resize polling. Two native fixtures changed colors while one changed dimensions. Closing one left the other active.
- Added the U-key window manager, positioning, scaling, rotation, per-panel quality and local world/dimension layouts. A separate Fabric test client exercised controls from the packaged JAR and rendered both fixtures at counters 396 and 409.
- Added per-session consent and a live control screen. Minecraft delivered a center click and typed character to the selected counter fixture. Calls before and after consent returned -1. A separate launch restored two saved layouts with zero connections.
- Live arrangement mode supports drag, right-drag, scroll, depth, apply and rollback. Minecraft smoke tests changed all six transform components and logged a 640 × 384 capped texture. Frustum checks skip off-screen uploads.
- Built and ad-hoc signed a universal macOS 14+ JNI library. Both arm64 and x86_64 slices are bundled in the client JAR. Changed the CI build host to macOS.
- Added non-overlapping initial placement, full-title tooltips, a short confirmation delay and a projection-aware drag scale. The fixture script verifies frame transfer, alpha, resize, rate limiting and independent cleanup.
- Verified the packaged build in Minecraft, including the U mapping, input revocation, restart, transform rollback and Xcode integration. See docs/VERIFICATION.md for coverage and limits.
