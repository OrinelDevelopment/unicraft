# Verification

## 1.2.0 · 14 December 2026

Tested with the packaged `unicraft-1.2.0.jar` in the isolated 26.4 client described below, on arm64 macOS with Vulkan/MoltenVK. Native ABI 4.

### Build and packaging

- `./gradlew --offline build` passed. `tests/run-native.sh` and `tests/run-native.sh --live` both exited 0.
- The Unicraft Debug external target in the adjacent Xcode project built successfully.
- The JAR contains `native/macos/libunicraft.dylib` with x86_64 and arm64 slices (`lipo -archs`), the `window.vsh` / `window.fsh` shaders and the client mixin config.

### Rendering contract

FrameTransfer keeps premultiplied alpha after the BGRA→RGBA permutation. The `unicraft_window` pipeline samples premultiplied texels with linear, clamp-to-edge filtering and divides by alpha in the fragment shader after interpolation, so transparent neighbors cannot darken edges. Do not reintroduce CPU unpremultiplication. The pipeline applies no directional lighting, lightmap, overlay or fog, and participates in Minecraft's OIT stages.

When a screen pixel covers more than one texel, the shader averages four rotated-grid taps across the pixel footprint (from `dFdx`/`dFdy`) instead of one bilinear sample. This reduces shimmering and dropped strokes in minified text without generating mipmaps every frame. [Far view](verification/1.2.0/far-minified.png) shows both fixtures rendering through that path at about 17 blocks.

### Automated runtime checks

A temporary Fabric driver (excluded from distribution) drove the real input handlers against two disposable AppKit fixtures selected by process ID. The VERIFY lines from the last run are in [runtime-spatial8.log](verification/1.2.0/runtime-spatial8.log).

1. **Free placement.** The preview followed the camera, then distance, rotation and roll changes applied. Left click confirmed. An earlier run checked a tilted window: the hit at u = 0.679, v = 0.573 arrived at the 420 × 252 pt fixture as drag/up at (285.3, 107.5) in AppKit coordinates. See [focused.png](verification/1.2.0/focused.png).
2. **Wall snap.** A temporary stone wall had its surface at Z = −3. Right-click snap placed the panel at Z = −2.988, yaw 0, pitch 0. After a camera turn the panel stayed at the same transform.
3. **Direct control on the wall.** Ctrl+I, then consent, released the cursor. The fixture logged a click, drag and up at (318.7, 99.1), scroll 3.0, the typed test text and Command-A. Esc ended control: `exit null grabbed true denied -1`, meaning no screen was open, the mouse was recaptured and native input was refused.
4. **Block outline suppression.** `GameRenderer.shouldRenderBlockOutline()` returned false when the crosshair hit the panel in front of the wall (the vanilla hit result was still BLOCK) and during control. It returned true on the bare wall once the panel moved away, so vanilla outlines are preserved. Compare [before](verification/1.2.0/wall1.png) (black outline square over the window) with [after](verification/1.2.0/wall-no-outline.png).

In one of three runs the session ended before the driver's Escape, so the Escape opened the pause menu. That run was not instrumented. `InteractionScreen` now logs `Window control ended (result, active, status)` so a recurrence can be attributed. The other two runs, before and after that change, were clean.

### 1.2.0 coverage limits

- Not exercised at runtime: cancelling a brand-new panel's placement, dragging outside the panel edge (logic clamps to the surface and keeps the last hit), more than two overlapping translucent panels, non-US keyboard layouts and rapid repeated drags under load.
- Minecraft reset the isolated client's improved-transparency option, so the OIT path is compiled in but has not been visually verified.
- Wall snap aligns the panel to the face normal and keeps the current roll. It does not compensate for oblique viewing angles.

## 1.1.0 · 14 December 2026

### Build and compatibility

The tested client used Minecraft 26.4, Fabric Loader 0.20.1, Fabric API 0.169.4+26.4, Java 27 and Vulkan with MoltenVK 1.4.2 on arm64 macOS. Kotlin targets JVM 25. The checked-out 26.4 Loom sources were used to check the GUI extraction, SDL input, camera, pose stack, texture manager and texture ownership APIs.

- `./gradlew --offline build` passed. Gradle had no JVM unit test sources. The native tests and game runs below are separate checks.
- The adjacent Xcode project's Unicraft Debug external target passed and invoked both buildNative and build.
- The macOS build compiles Swift and JNI separately for arm64 and x86_64, combines the slices with lipo and ad-hoc signs the library. codesign verification passed for both slices. Only arm64 was executed. There was no notarization, publication or remote CI run.
- A standalone JVM loaded the JAR resource and returned ABI 3. The packaged library matched native/build/libunicraft.dylib. The JVM maps a private temporary file and unlinks it after loading.
- The tested JAR and Gradle output had the same SHA-256 digest, `46ad099b6d199666b261a0dd6a91ae4bee91f8b6cc6e6a28b68ba56e545176e8`. Rebuilds can differ.

### Regression tests

Run `tests/run-native.sh` for the CPU tests. They check slot replacement, consuming a frame only once, size races, pixel stride, channel permutation, partial alpha and rejection of other formats.

Run `tests/run-native.sh --live` in a graphical macOS session with capture permission. The script starts two disposable AppKit fixtures and selects them by process ID. It sends no input. The first changes size and the second redraws every 25 ms. In an 8.5 second trial the native consumer observed 125 samples at a 15 fps cap and 42 at 5 fps, two output sizes and multiple colors on both streams. Closing slot zero left slot one live. These numbers measure acquisition and conversion under a synthetic load, not game FPS.

### In-game verification

An isolated copy of the user's world and a separate game directory were used. A temporary Fabric test mod invoked the actual in-game widgets and screen event handlers. The client loaded the packaged Unicraft JAR from mods with the checkout's development classes and resources removed from the launch classpath. The test driver is excluded from distribution. The following steps reproduce the checks manually.

1. Open two changing, non-sensitive windows. Use U and Add window twice. Verify that both contents change simultaneously. The test selected two isolated counter windows. The first run showed 396 and then 409 on both panels. The final run used different counters. Compare [frame A](verification/live-1.png) and [frame B](verification/live-3.png).
2. Resize one window repeatedly. Its texture followed changes between 840 × 504 and 1080 × 504. The other remained live. Setting the second cap to 640 produced 640 × 384. Rounded corners exposed the world behind the windows.
3. Move, rotate, tilt, change depth and scale in [Arrange in world](verification/arrange.png). Save with Enter. The test changed width from 2 to 2.2 blocks and yaw by 15 degrees. Restarting restored both positions and quality settings with no sources connected. Another edit followed by Esc restored all six prior transform fields.
4. Choose Interact on a disposable test window only. Check the target and confirm once. The approved input fixture counted one additional click and one additional key event. The center click landed at approximately (210.7, 126) on its 420 × 252 window. Native calls before and after the [session](verification/input.png) returned -1. No input was sent to other apps. This tests the screen handlers through JNI to the destination app, without requiring physical mouse or keyboard hardware. Other applications may interpret synthetic text differently.
5. Exit the client normally. Saving and shutdown were logged. No system permissions were modified. The launcher reported unrelated online authentication warnings during local singleplayer tests.

### Resource ownership

Each slot owns one SCStream, a serial sample queue, and one pending CVPixelBuffer. The callback replaces the pending reference. The consumer takes a strong reference before releasing the lock and locking the pixel base address. A size race preserves the pending buffer. Accelerate converts padded premultiplied BGRA to tightly packed RGBA. (1.1 unpremultiplied here; since 1.2 the shader does it.) JNI checks direct capacity before writing.

The render thread owns the NativeImage and TextureResources. The external provider does not free the handle. Textures are reused for constant output dimensions, released on replacement or disconnect, and skipped outside the camera frustum except when needed by the control preview. Capture still runs off-screen. Size checks occur twice per second. Layouts are atomically replaced and keyed by a digest of world path or server address plus dimension. Server networks that share an address and dimension also share the same local layout key.

Input uses a short-lived weak reference to the selected stream. Each dispatch checks system authorization, stream identity, owner PID, focused Accessibility element and unique window geometry. Clicks carry the target window number. Since 1.2, pointer events are window-numbered AppKit NSEvents delivered with CGEvent.postToPid, and scrolls keep that window association. Keyboard events go to the owning process, so a focus change between validation and OS dispatch remains a platform limitation. There is no global event tap or clipboard bridge.

### Coverage limits

Two simultaneous windows were exercised, not a six-window stress test. Intel execution, other macOS releases, multiplayer server changes, sustained 4K performance and arbitrary third-party app compatibility remain unverified. The test did not revoke system permissions or modify the user's privacy settings.
