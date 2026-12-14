# Unicraft development

Each stage has a build and test gate. Local development targets Minecraft 26.4 and macOS.

- [x] Package the matching JNI library and load it without checkout paths.
- [x] Isolate streams and buffers, enumerate windows and follow size changes.
- [x] Manage in-world panels through a keyboard-accessible screen. Save layouts per world.
- [x] Gate targeted mouse and keyboard events behind deliberate interaction and system authorization.
- [x] Exercise the packaged mod, Xcode build, input, persistence and resource cleanup.
- [x] 1.2: unlit rendering, free and snapped placement, direct in-world control, outline suppression.
- [x] 2.0: unified sources, window manager, display capture, desktop mode, hardware blocks, virtual machines.

## 2.1 development

- [x] Compile direct click focus and hotbar placement against 26.4. Standalone WindowTest covers button IDs, slot conflicts, layout round trips, cancellation state, rotation and drag clamping.
- [ ] Verify direct first press, side and corner resizing, desktop consent cancellation, native text selection, drag release, scrolling, focus switching and Escape in a freshly launched client.
- [ ] Verify slot markers, placement cancellation, world reload and monitor configuration in game.
- [ ] Stress live texture replacement on MoltenVK. The standalone upload test checks buffer lifetime with simulated GPU interfaces.

## Remaining validation

- Exercise the Intel slice on Intel hardware and test the oldest targeted macOS version.
- Profile six simultaneous windows and sustained high-resolution capture.
- Check multiple displays with different pixel densities and several multiplayer servers.
- Expand app-specific input compatibility tests with consent.
- Verify the OIT path visually, overlapping translucent panels and non-US keyboard layouts.
- Exercise display hot-plug and resolution changes, simultaneous multi-display capture and multiplayer ownership.
- Possible next steps: macOS guests (IPSW install flow), layout-aware VM text input, spanning one display across several monitors, a VNC/RDP source kind.
