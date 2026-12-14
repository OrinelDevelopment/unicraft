# Unicraft 1.2

Place live macOS windows in a Minecraft 26.4 world. The client captures individual windows through ScreenCaptureKit and renders them as unlit, translucent panels that can float freely or snap to block faces. Nothing is sent to a game server or other players.

![A live window snapped to a wall, under direct control](docs/verification/1.2.0/wall-no-outline.png)

## Install

Build on macOS with Xcode and a JDK supported by the project. Run `./gradlew build` and put **build/libs/unicraft-1.2.0.jar** in the client mods directory with Fabric API and Fabric Language Kotlin. Choose Fabric Loader 0.20.1 or later for Minecraft 26.4. The bundled universal library targets macOS 14 or newer. No separate native install or PNG is needed.

For a development launch use `./gradlew runClient`. The external Xcode target uses the same Gradle tasks. The host needs normal Screen Recording access for capture. If macOS denies the request, review the permission for the launching app in System Settings and restart the client if prompted.

## Controls

Press **U** in a world. Rebind **Manage macOS windows** in Controls under Miscellaneous.

| Control | Effect |
| --- | --- |
| Add window | Pick a macOS window by ID, title and dimensions, then place it (see Placement). Use the page arrows and Refresh. |
| Change window | Replace the source while keeping the panel location and settings. |
| Place | Re-enter the live placement preview for this panel. |
| Adjust | Left-drag to move, right-drag to turn or tilt, scroll to scale. Up and down change depth. Enter applies and Esc rolls back. |
| Position & size | Adjust world X, Y, Z, width, yaw or pitch. Tilt wraps through a full turn. Change the step or use Bring here to recenter. |
| Capture quality | Cycle the longest edge from 640 to 3840 pixels and the rate cap from 5 to 60 fps. Defaults are 1280 and 30. |
| Interact | Same as aiming at the panel and pressing Ctrl+I (see Direct control). |
| Disconnect | Stop capture and retain the saved position. |
| Remove panel | Delete the local panel and stop its capture. This leaves the native window open. |

![Manager](docs/verification/desk.png)

### Placement

A new panel follows your view while you keep normal movement and mouse look. It stays where you confirm it.

| Input | Effect |
| --- | --- |
| Left click or Enter | Confirm placement |
| Right click | Toggle snapping to the block face under the crosshair |
| Scroll | Change free-floating distance |
| Shift + scroll | Scale |
| Arrow keys | Turn and tilt (Shift for 1° steps instead of 5°) |
| Z / X | Roll |
| Esc | Cancel. A new panel is removed; an existing one returns to its previous transform. |

Snapped panels sit 0.012 blocks in front of the face to avoid depth fighting.

### Direct control

Aim at a live panel and press **Ctrl+I**. After you choose Allow once, Minecraft releases the cursor while the world stays visible. Clicks, drags, scrolling, typed text and modifier shortcuts are projected onto the panel surface, including rotated and tilted panels. Ctrl+I or Esc ends control and recaptures the mouse. Block selection outlines and the crosshair are hidden while a panel covers the target, during placement and during control.

Up to six slots are available per world and dimension. A resized source updates the capture configuration within the next polling interval plus stream latency. The width in blocks remains fixed and height follows the captured aspect ratio.

## Privacy and input

A window's live contents are visible in screenshots and broadcasts of your game. Select only content you intend to show. The picker can include named windows from other Spaces. A minimized or suspended window may need to be made visible again.

Input is off by default. Each session requires explicit in-game confirmation and macOS Accessibility authorization for the host. The mod checks permission without changing it. It sends left and right clicks and drags, double clicks, scrolling, Unicode text, navigation and editing keys and shortcuts with Command, Option, Control or Shift. Esc belongs to Minecraft. Keyboard shortcuts use US virtual key codes, so layout-dependent shortcuts may differ. There is no global event tap or clipboard bridge.

The target must be the application's focused window, with a unique matching frame. If several windows of one app overlap exactly, move one or focus the intended window first. Missing permissions, failed checks and lost game focus end control; a pending mouse-up is delivered when control ends mid-drag. Some apps reject background input. Disconnect and reconnect if capture stops.

Only geometry and capture preferences are saved, under `config/unicraft/` in the game directory. After returning to a world choose **Connect** for each saved position. Window identifiers, titles, pixels, typed text and consent are excluded from layout files.

## Development

- [Build and verification notes](docs/VERIFICATION.md)
- [Roadmap](ROADMAP.md)
- [Changelog](CHANGELOG.md)
- [Historical single-window diagnosis](LIVE_CAPTURE.md)

The project retains its [CC0 license](LICENSE).
