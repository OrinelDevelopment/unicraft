# Unicraft 2.0 architecture

## Layers

| Layer | Technology | Files |
| --- | --- | --- |
| Minecraft integration | Fabric, Kotlin (JVM 25 bytecode), Java mixins | `src/main`, `src/client` |
| Native bridge | C JNI | `native/bridge/jni_bridge.c`, `native/include/unicraft.h` |
| Capture, input, window management | Swift, ScreenCaptureKit, Accelerate, Accessibility | `native/macos/*.swift` → `libunicraft.dylib` (universal) |
| Virtual machines | Swift, Virtualization.framework, optional QEMU | `native/vm/*.swift` → `UnicraftVM` (universal, entitlement-signed) |
| Rendering | Minecraft's GPU API on Vulkan/MoltenVK, custom pipeline | `PanelMaterial.kt`, `shaders/core/window.*` |

`native/build.sh` builds both native products for arm64 and x86_64. Gradle (`buildNative`) and the Xcode external target call it and package both in the JAR.

## One source model (native ABI 5)

Every slot (16) holds a `FrameSource`. Three kinds share `FrameBuffer`, the BGRA→RGBA vImage transfer, the reused `NativeImage` and GPU texture, the `unicraft_window` pipeline, hit-testing and the input routing.

| Kind | Frames | Input | Native resize | Lifecycle |
| --- | --- | --- | --- | --- |
| Window | `CaptureStream`, SCK desktop-independent window filter | Window-numbered NSEvents → `postToPid`, after AX validation that the window is the app's unique focused window | AX size/position with edge anchoring; minimize, zoom to the visible frame, close, raise | Window disappearance → stop reason 1 |
| Display | `CaptureStream`, SCK display filter that always excludes the host process | Virtual pointer: hit-tests the topmost window of another process (skipping WindowServer and full-display overlays) and posts window-numbered events to it; keys go to the last clicked app. The real cursor never moves | – (follows mode and scale changes) | Display removal → stop reason 1 |
| VM | `SharedStream`: seqlocked shared-memory framebuffer written by the helper | JSON lines to the helper's stdin; the helper calls the VM view's responder methods (no Accessibility, no host input) | Guest-driven | Helper process events and exit codes |

Kotlin mirrors this in `SourceKind`, `Source`, `SourceRef` and `Panel`. `PanelInput` routes a panel's input to the native session or to the VM helper. Everything else (renderer, frames, dock, desktop mode, monitors) does not care about the kind.

### Why display input never uses HID events

Posting HID-level events would move the real cursor. It would also hand keyboard focus to whatever is under it. In desktop mode, that is the Minecraft window covering the screen. Window-numbered events posted to a process keep Minecraft focused, so the exit binding and the hold-Escape fallback always reach Unicraft.

Limitation: the menu bar belongs to the frontmost app, which is Minecraft. Menu bar and app-activation semantics therefore differ from real use.

## Spatial window manager

- **Chrome:** `Chrome` derives title bar, border and button geometry from the panel width. The same numbers drive rendering (`WindowRenderer.chrome`) and hit-testing (`Spatial.intersect` → `Region.CONTENT/TITLE/BUTTON/EDGE`). The frame is a backplate with back face and sides. Vertex colour selects the shader mode (content, face, side, button).
- **Stacking:** panels are ranked by `order`. Each rank lifts the panel 0.0025 blocks along its normal, in both rendering and picking, so coplanar panels never z-fight and the front one receives input.
- **Native resize at constant texel density:** a border drag converts plane deltas (on the plane frozen at press time) into points using the panel's density (points per block) and calls AX resize, throttled to about 30 Hz. When the native size changes, `Panel.syncNative` rescales the world width and shifts the centre so the opposite edges stay fixed. Shift-scroll changes only the spatial scale and resets the density.
- **Persistence:** layout v2 adds kind, reconnect key, minimized flag, order, frame flag and density. 1.x files load unchanged because new fields default to null, zero or false.

## Rendering and quality

- **Filtering:** the shader samples premultiplied texels and unpremultiplies after interpolation. Minified panels use an anisotropic footprint filter: up to 8 taps along the major axis of the screen-pixel footprint and ±¼ across it. Oblique text stays readable.
- **Adaptive capture:** each panel's on-screen size picks the capture limit (`SCStream.updateConfiguration`, no new stream). Off-screen panels drop to 2 fps and small ones to 10 fps. This acts as a dynamic level of detail at the source.
- **Mipmaps (investigated):** a per-frame GPU mip chain would need an extra full-resolution pass for every frame of every stream. Adaptive capture plus footprint filtering keeps minification near 1–2×, which is where the filter is effective. A mip chain was not implemented.
- **Transparency:** the pipeline is translucent with depth writes, `sortOnUpload` orders quads back to front, and OIT stages are compiled in. Overlapping panels are separated by lift and stacking order.
- **IOSurface → Vulkan (investigated):** ScreenCaptureKit delivers IOSurface-backed buffers. Zero-copy import would need `VK_EXT_metal_objects` or external-memory import through Minecraft's GPU abstraction, which exposes neither. Unicraft keeps one vImage permutation into a reused, tightly packed buffer and one texture upload per new frame.

## Desktop takeover

`DesktopScreen` draws the display or VM texture letterboxed over the whole window. A mixin sets `GameRenderState.shouldRenderLevel = false` after `GameRenderer.extract` assigns it. The level is then neither extracted nor rendered, and the HUD is skipped, so the world costs no GPU time. Frames for the active panel are pulled by the screen itself.

Exit paths:
- The configured binding, checked by the keyboard mixin before Minecraft or any screen sees the key.
- The physical Escape key held for 1.5 s, polled each tick.
- Lost focus.
- The source stopping.

## Hardware (server side)

`DeviceBlock` (and `MonitorBlock` for the `wall` property) has horizontal facing, shapes and a block entity for the computer, monitor and server.

`DeviceConfig` is the only payload. The server validates reach (8 blocks), block type, link distance (16) and ownership (owner or gamemaster) before changing anything. Block entities sync through standard update packets.

On the client, `MonitorPanels` tracks loaded monitor, computer and server entities through Fabric lifecycle events. It creates monitor-bound panels only for the local owner's monitors whose computer is powered, with the transform taken from facing, mount and size.

## Virtual machines

**Process model.** Virtualization.framework requires the `com.apple.security.virtualization` entitlement on the process that creates the VM. A JVM started by a launcher cannot carry it. `UnicraftVM` is therefore a separate executable, ad-hoc signed with that entitlement, embedded in the JAR. It is extracted to `~/Library/Application Support/Unicraft/helper/<sha>/`; the Mach-O embeds its signature, so extraction preserves it. There is one process per machine, so a guest crash or helper crash cannot take Minecraft down.

**Display.** `VZVirtualMachineView` presents the scanout as an IOSurface layer, whether or not its window is visible. The helper exports that surface to `display.frames`:
- A 64-byte header (magic, seq, width, height, stride) followed by BGRA rows.
- Alpha is forced to opaque, because guest framebuffers are XRGB.
- An odd sequence number marks a write in progress.

The dylib maps the file read-only and discards frames whose sequence changed during the copy. Capturing the helper window through WindowServer was rejected: in fullscreen Spaces that window is never on screen.

**Configuration** (`vm.json`, shared with Kotlin):
- EFI boot loader with a persistent variable store, or Linux kernel boot.
- Persistent generic machine identifier and MAC address.
- Sparse raw disk; ISO attached as read-only USB mass storage.
- NAT networking, virtio-gpu, USB keyboard and absolute pointer, entropy and balloon devices.
- Serial console written to `console.log`.

**Lifecycle:**
- `start`, `stop` (ACPI request), `kill`, `pause`/`resume`.
- `suspend` saves machine state and quits; the next start restores it (Apple silicon, macOS 14+; the x86_64 slice does not compile those APIs).
- When stdin reaches EOF (Unicraft exited or crashed), the helper requests a shutdown and forces it after 20 s.

**ISO library.** `IsoLibrary` stores only paths (`iso-library.json`): added files and added folders, plus `/Volumes/*`, scanned three levels deep on a virtual thread. Architecture comes from the ISO 9660 directory `/EFI/BOOT` (`BOOTAA64`, `BOOTX64`, `BOOTIA32`), read-only, with the file name as a fallback. Results are cached by path, size and modification time. Media are attached read-only and never copied.

**QEMU backend.** The same helper protocol drives a user-installed QEMU: aarch64 with HVF and EDK2 firmware, or x86_64 with TCG. QEMU runs headless; frames come from QMP `screendump` and input from QMP `input-send-event` with a USB tablet. QEMU writes a pidfile, so Unicraft can stop an orphaned QEMU if the helper is killed.

**Investigated, not supported:**
- *macOS guests:* they need `VZMacOSBootLoader`, an IPSW restore image and a lengthy install through `VZMacOSInstaller`. That conflicts with "never download images automatically", and the UI flow was not built.
- *Windows 11 ARM on Virtualization.framework:* the installer ISO booted, but the guest never drew to the framebuffer and idled at 0 % CPU. Virtualization.framework has no Windows drivers or TPM. Use the QEMU backend for such guests.

## Security invariants

- Capture never includes Minecraft, and only user-selected sources are captured.
- Input to macOS requires per-session in-game consent, Accessibility trust and event-posting permission. It is validated on every event, and there is no global event tap.
- Monitors capture only for their owner.
- VM media is read-only. Disks are created and deleted only after confirmation. Nothing is downloaded.
- System permissions are checked, never changed.
