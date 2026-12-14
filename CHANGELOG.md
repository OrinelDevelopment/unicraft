# Changelog

## 2.1.0-dev · Unreleased

- Pointing at panels uses the crosshair: clicks, hover, drags, scrolling and keyboard capture work without opening a screen or releasing mouse look. Ctrl+I still opens free-cursor control.
- New Resize setting: **Panel only** (default) scales the panel in the world with its aspect ratio, **Native window** resizes the macOS window. A per-panel override sits under Quality. Native resizing no longer falls back to panel scaling after a transient Accessibility failure mid-drag, and the world size tracks the native size at constant texel density.
- Panel-only scaling does not change a stream's capture resolution: adaptive quality sizes the capture from the panel's size before scaling.
- `tests/run-client.sh` runs the JVM client tests.
- Added a saved Keyboard capture setting with shortcut, macOS text field detection and click-to-type modes. Existing installations keep the shortcut default.
- Clicking, dragging and scrolling now leave Minecraft movement and keyboard bindings active. A second mouse button no longer interrupts a drag.
- Ctrl+T captures the targeted panel’s keyboard and shows a small indicator. Rebind the letter under Controls → Unicraft. Escape ends control and clears held input. The activation chord stays out of the guest. Ctrl+I and desktop mode remain available.
- Removed the in-world input confirmation dialog. macOS permission and target checks and the separate desktop-mode confirmation remain in effect.
- Enlarged side and corner resize targets, including on frameless panels. VM and display panels scale without changing the source resolution.
- Shift + middle-click stores and retrieves free-standing panels in client-side hotbar slots. Placement cancellation restores the binding.
- Transparent pixels remain click-through when upload buffers are busy.
- Panel uploads now use two reusable GPU-fenced buffers. VM frame reads tolerate truncated files and the helper handles closed pipes. Added guest key transitions and layout selection.

## 2.0.0 · 14 December 2026

First public release. Unicraft is now MIT licensed, has a proper icon, and ships with Modrinth and CurseForge publishing support.

- Windows and Linux clients load the mod without its macOS features. A key-binding crash on those platforms was fixed.

- **Unified sources** (native ABI 5): windows, whole displays and virtual machines share one frame, texture, render and input pipeline. There are 16 slots with stop reasons and in-place adaptive tuning.
- **Window manager:**
  - 3D frames with close, minimize and maximize buttons.
  - Native resizing by dragging the border, with constant texel density.
  - Title-bar moves, stacking order with raise, realign toward the player, and native minimize, restore, maximize and close through Accessibility.
- **Displays:** full-display capture that always excludes Minecraft, Retina-exact, followed across mode changes. Display control uses a virtual pointer that never moves the real cursor.
- **Desktop mode:** world and HUD are skipped entirely; exit by binding, by holding Escape, on focus loss or when the source stops.
- **Hardware:** Unicraft Computer, Monitor (desk or wall, 1–4 blocks), Keyboard, Mouse and Server.
  - Original textures, models, recipes and a creative tab.
  - Persistent, owner-only, server-validated configuration.
- **Virtual machines:** the `UnicraftVM` helper, signed with the virtualization entitlement, runs Virtualization.framework guests.
  - The display is exported through a shared-memory framebuffer.
  - Input is forwarded without macOS permissions.
  - Lifecycle: start, shutdown, force stop, restart, pause and suspend.
  - Sparse disks with confirmation; the user picks the media.
  - A QEMU backend (ARM64/HVF, x86_64/TCG) is used when QEMU is installed.
- **ISO library:** ISOs are referenced where they are and never copied. Added files, added folders and mounted drives are listed with EFI-detected architecture and compatible backends; missing media are flagged.
- **Manager redesign:**
  - Compact, flat rows with real app icons and the names people know apps by, from the app's display name rather than the process (for example "DaVinci Resolve", not its executable).
  - Window titles are dimmed, and windows of one app are grouped.
  - Displays and VMs use system symbols, and dock tiles carry the app icon.
  - Older layouts keyed by process name still reconnect.
- **Usability:**
  - A redesigned manager and a dock with live thumbnails.
  - Keybindings in their own category.
  - Settings for stream, fps, capture-size and VM limits.
  - Anisotropic footprint filtering, and less HUD text.
- **Reliability:**
  - Transient Accessibility failures no longer end control sessions.
  - Control sessions log why they ended.
  - Orphaned QEMU processes are reaped.
  - QEMU key events are paced, so fast typing no longer drops keys.
  - The helper ignores SIGPIPE, so a guest `poweroff` reports as a clean stop.
  - x86 guests boot their ISO from an AHCI CD-ROM.
  - Modifier keys reach Apple Virtualization guests through explicit flagsChanged events.
  - Closing Minecraft shuts guests down gracefully, then forces them after 20 s.

## 1.2.0 · 14 December 2026

- Added a dedicated unlit window pipeline (`unicraft:core/window`) with no directional lighting, lightmap, overlay or fog. It uses linear clamp-to-edge sampling, filters premultiplied alpha and integrates with OIT. Native ABI 4 keeps frames premultiplied.
- Minified panels average a derivative-sized rotated-grid footprint for more legible distant text.
- Added free spatial placement with live preview, retained mouse look, distance, scale, yaw, tilt, roll and block-face snapping. Removed the 16-block width and ±90° tilt limits.
- Added Spatial raycasting from Minecraft's final projection (reversed depth, view bob), with transparent-pixel rejection, nearest-panel selection and block occlusion.
- Replaced the fullscreen preview with direct in-world control (Ctrl+I). The cursor is projected onto rotated surfaces, with drags, right drags, scrolling, Unicode text and modifier shortcuts.
- Pointer events are now window-numbered NSEvents posted to the target PID. All consent, Accessibility, PID, focus and geometry checks are retained.
- Block selection outlines and the crosshair are hidden while a panel covers the target, during placement and during control.
- Shortened placement HUD text. Control sessions log why they ended.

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
