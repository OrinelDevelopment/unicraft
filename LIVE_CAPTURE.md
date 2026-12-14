> Historical 1.0 investigation. For the current window picker and controls see [README.md](README.md).

# Unicraft live capture verification

## Diagnosis · 14 December 2026

The original 16:04 client log showed repeated zero returns. The matching Gradle daemon output listed visible Terminal window 8205, then selected 8206 and reported stream startup. The discovery and capture queries had different visibility filters. The second query accepted the first Terminal-owned window, including hidden auxiliary windows.

A direct ScreenCaptureKit probe of 8206 (untitled, off-screen, 500 × 500 points) returned one suspended sample with no image buffer. A visible test Terminal produced 179 complete samples with images over three seconds. The original C bridge had already validated the destination. Swift returned 0 because the frame slot stayed empty. A size mismatch would have returned -1. The old PNG remained visible because the renderer initialized its texture from that file before any stream sample arrived.

The dylib also predated the latest WindowStream.swift edit. Gradle now builds the Swift and C sources together for macOS assemble and runClient. The Xcode external target invokes Gradle with an empty action on this machine, so the macOS default task is build.

## Runtime contract

- Fabric starts capture at CLIENT_STARTED, after macOS window initialization. An earlier startup test hit a CGS_REQUIRE_INIT assertion. Native initialization schedules discovery asynchronously.
- Swift selects a visible, normal-layer, titled Terminal window by default. UNICRAFT_TERMINAL_ID restricts selection to a specific visible Terminal window. Discovery retries every two seconds for up to 30 seconds if none matches. Permission errors and stream failures are reported separately.
- ScreenCaptureKit outputs BGRA at the configured pixel size. Only ready, complete samples enter the locked latest-frame slot. A newer sample replaces a pending one. The consumer takes a strong reference and releases the slot lock before pixel conversion.
- frameSize packs width into the upper 32 bits and height into the lower 32 bits. The reader rechecks both under lock. A mismatch preserves the pending frame for a later poll. copyFrame returns 1 for a successful copy, 0 for no matching pending frame, and -2 for invalid memory or conversion errors. JNI validates direct capacity. Accelerate uses the source row stride and writes tightly packed RGBA while the pixel buffer is locked.
- The local Loom 26.4 sources for NativeImage, TextureResources, ExternalTextureProvider and TextureManager determine ownership. from2dImage uploads once. Later updates use writeToGpuTexture on the render thread. The external provider does not free the handle, so Unicraft closes replaced resources and disposes its image and texture at client shutdown. The existing two-block by one-block quad remains at (0, 100, 0).
- The capture resolution is set at stream startup. If delivered dimensions change the renderer reallocates. Resizing a window can instead leave ScreenCaptureKit scaling into the configured output. Dynamic stream reconfiguration and reconnect after a terminal stream error are outside this fix.

## Reproduce

1. Use one dev client. Open a visible Terminal with non-sensitive content and leave it visible during discovery. Grant normal macOS screen recording access if prompted. Avoid displaying secrets in the captured window.
2. Run the following in the test Terminal. Stop it with Control-C.

   ```sh
   n=0
   while true; do
     n=$((n+1))
     printf '\033[H\033[2J\033[0m'
     for row in {1..18}; do
       printf '\033[97;%dm  UNICRAFT LIVE %04d                  \033[0m\n' "$((41+n%3))" "$n"
     done
     sleep 1
   done
   ```

3. From the project root run `./gradlew runClient`. For multiple windows, use `UNICRAFT_TERMINAL_ID=12345 ./gradlew runClient` with the current decimal window ID. IDs change when windows reopen. The development loader uses the existing absolute native path in this checkout.
4. In a local test world with commands enabled, use `/tp @s 0 99 4 180 0` and look at the quad. Check that the number advances and the colors follow the Terminal. One allocation log is expected per output size. The quad waits for a valid frame and retains the last upload during gaps.

## Executed checks

- Native clang and swiftc build, Gradle offline build on JDK 27, and Xcode Debug external target passed. Confirmed buildNative and build in the Xcode output. Gradle has no JVM test sources.
- Run the separate native regression with `swiftc native/macos/Frame*.swift tests/frame-transfer/main.swift -o build/frame-test && build/frame-test`. It passed latest-frame replacement, mismatched dimensions, single consumption, row stride, channel order, alpha and unsupported format checks. A separate Java 21 JNI harness copied 117 frames and checked undersized and heap buffers.
- Concurrent Java 27 tests encountered ScreenCaptureKit -3805. After a normal save and quit of the old dev client, the single Java 27 client captured successfully. This observation does not establish a general macOS concurrency limit.
- Minecraft 26.4 singleplayer ran on a copy of the world using the Loom client classpath, Vulkan and MoltenVK 1.4.2. The verified run selected test Terminal 39572 explicitly. One 1754 × 998 texture creation was logged. Independent captures of Minecraft window 39675 from 16:28:22 through 16:28:26 showed 0025 green, 0026 blue, 0027 red, 0028 green and 0029 blue on the in-world quad. The client then saved and quit normally. Online authentication warnings did not prevent the local test.
- Local evidence in build/verification includes p1.png through p5.png and live.mp4, a silent sequence of those five samples at one per second. It establishes changing in-world content, not a sustained frame rate. A Gradle clean removes these artifacts. No physical window resize was tested in-game.
