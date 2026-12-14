# Unicraft development

Each stage has a build and test gate. Local development targets Minecraft 26.4 and macOS.

- [x] Package the matching JNI library and load it without checkout paths.
- [x] Isolate streams and buffers, enumerate windows and follow size changes.
- [x] Manage in-world panels through a keyboard-accessible screen. Save layouts per world.
- [x] Gate targeted mouse and keyboard events behind session consent and system authorization.
- [x] Exercise the packaged mod, Xcode build, input, persistence and resource cleanup.
- [x] 1.2: unlit rendering, free and snapped placement, direct in-world control, outline suppression.
- [x] 2.0: unified sources, window manager, display capture, desktop mode, hardware blocks, virtual machines.

## Remaining validation

- Exercise the Intel slice on Intel hardware and test the oldest targeted macOS version.
- Profile six simultaneous windows and sustained high-resolution capture.
- Check multiple displays with different pixel densities and several multiplayer servers.
- Expand app-specific input compatibility tests with consent.
- Verify the OIT path visually, overlapping translucent panels and non-US keyboard layouts.
- Boot an ARM64 guest OS under Virtualization.framework and verify suspend to disk. QEMU x86_64 already boots Alpine Linux with input, networking and shutdown verified.
- Exercise display hot-plug and resolution changes, simultaneous multi-display capture and multiplayer ownership.
- Possible next steps: macOS guests (IPSW install flow), layout-aware VM text input, spanning one display across several monitors, a VNC/RDP source kind.
