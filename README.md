# Unicraft 2.1 development build

A spatial computing environment inside Minecraft 26.4 on macOS. Native windows, whole displays and real virtual machines become panels in the world. You can move, frame, resize and control them, mount them on in-game monitors, or take over the whole game window as a macOS desktop.

![A VM, a monitor and Unicraft hardware in the world](docs/verification/2.0.0/vm-in-world.png)

## Install

Build on macOS with Xcode and a JDK supported by the project. Run `./gradlew build` and put **build/libs/unicraft-2.1.0-dev.jar** in the mods directory with Fabric API and Fabric Language Kotlin (Fabric Loader 0.20.1 or later). The JAR contains a universal (arm64 and x86_64) capture library and the signed `UnicraftVM` helper. Install it on servers too: the hardware blocks are registered on both sides. The client needs macOS 14 or newer.

Permissions macOS asks for, each only when you use the feature:

| Permission | Used for |
| --- | --- |
| Screen Recording | Window and display capture |
| Accessibility | Input to macOS windows and native window management |
| None | Virtual machine display and input (both stay inside the guest) |

## Windows, displays and virtual machines

Press **U** to open the manager. Sources are listed by their real app name and icon, grouped by app, with window titles alongside. **+ Window**, **+ Display** and **+ VM** start a source. Every new panel follows your view and faces you until you click to place it.

| Input while placing | Effect |
| --- | --- |
| Left click / Enter | Place |
| Right click | Toggle snapping to the block face under the crosshair |
| Scroll / Shift + scroll | Distance / scale |
| Arrows, Z / X | Turn and tilt, roll (Shift for 1° steps) |
| Esc | Cancel |

Panels have an optional 3D frame with a title bar:

- **Close**, **Minimize** and **Maximize** buttons act on the real macOS window.
- Dragging the **title bar** moves the panel in its plane.
- Drag any **side or corner** with the left mouse button, even with frames hidden. By default this scales the panel in the world and keeps its aspect ratio. Set **U → Settings → Resize** to *Native window* (or override one panel under Quality) to resize the real macOS window instead; the panel then follows the window at the same text sharpness. Displays, VMs and apps that reject resizing always scale in the world. Block-mounted monitors keep their block size.
- Overlapping panels keep a stacking order. The one you interact with comes to the front.

### Direct control

Aim at a live panel and **left-click, right-click or scroll**: the crosshair is the pointer. Mouse look, movement keys, chat and other Minecraft bindings stay active and no menu opens. Hover follows the crosshair, and you drag (for example to select text or move a slider) by holding the button and turning your view. Use **Ctrl+I** when you want a free mouse cursor over the world instead. Hold Shift while scrolling from the world to change hotbar slots over a panel. Shift + right-click on a monitor keeps its block controls accessible.

Open **U → Settings → Keyboard capture** to cycle through three saved modes.

| Mode | When typing goes to the panel |
| --- | --- |
| Ctrl+T (default) | Press the configured shortcut. |
| Text fields | Left-click a macOS field, text area or combo box that reports focus at the clicked position. Only the role and bounds are checked. Use the shortcut if an app does not expose its fields or for a VM. |
| On click | Left-click inside any panel’s content, including a VM. Scrolling, dragging the frame and resizing do not start keyboard capture. |

- **Ctrl+T** captures the keyboard for the panel under the pointer or crosshair. A small indicator appears in the upper right. Rebind the letter under Controls → Unicraft → Capture window keyboard. The shortcut always uses Ctrl and remains available in automatic modes. Plain T opens chat outside capture.
- **Esc** releases input and restores mouse look. During capture, Shift+Esc sends Escape to the target. **Ctrl+I** retains full control and also exits an existing session.
- The first click or scroll goes directly to the target when macOS permits it. On a display, click a window to select the keyboard destination. The real cursor stays in place.
- Clicking another panel starts a mouse-only session. Dragging past an edge stays captured by the original panel. Cross-app file transfers are unsupported.

### Carry a window

Select a hotbar slot, aim at a free-standing panel and **Shift + middle-click**. A blue tab marks the slot. Your item stays in place. Select the marked slot and repeat the gesture to start placement. Left-click to place or press Esc to return it to the slot. An occupied slot always retrieves its panel first.

Bindings belong to the local world and dimension. A stored panel keeps its stream connected, skips world texture uploads and uses reduced capture rates with adaptive quality enabled. Reconnect a disconnected source in the manager. Block-mounted monitors stay with their blocks.

### Desktop mode

**Ctrl+D** while aiming at a display or VM panel (or from the dock or manager) hides the world and HUD and shows only that desktop, with full input. Ways to leave:

- **Ctrl+Backspace** (rebindable). This is checked before any screen sees the key.
- Holding **Esc** for 1.5 s. This is polled from the physical key state.
- Minecraft losing focus, or the source stopping.

Minecraft itself is always excluded from display capture.

### Dock and shortcuts

**J** opens the dock: live thumbnails of every panel. From it you can focus (the camera turns to the panel), minimize or restore, bring a panel here, disconnect, or reconnect everything by app, display or VM name. **Ctrl+O** turns a panel to face you. All bindings live under Controls → Unicraft.

## Hardware

Find the blocks in the *Unicraft Hardware* creative tab or craft them (recipes use iron, glass panes, redstone, quartz and buttons).

| Block | Use |
| --- | --- |
| Computer | Power on or off, link monitors within 16 blocks, choose each monitor's source and width (1–4 blocks) |
| Monitor | Desk stand or wall mount (place it against a wall). Shows a window, display or VM |
| Keyboard | Controls the nearest live monitor |
| Mouse | Opens the dock |
| Server | Opens the virtual machine manager and remembers a machine |

Configurations persist with the world. A monitor captures only on its owner's Mac and only while its computer is on. Other players see the dark block model.

## Virtual machines

Open a Server block (or + VM → manager) and create a machine. You choose cores, memory, disk size, backend and installation media. Nothing is downloaded. The ISO is attached read-only. Disks are sparse and are created only after you confirm, and only if there is enough free space. Deleting a machine also asks first.

| Backend | Guests | Notes |
| --- | --- | --- |
| Apple Virtualization | ARM64 guests on Apple silicon (x86_64 guests on Intel Macs) | EFI or kernel boot, NAT, virtio-gpu. Suspend to disk on Apple silicon with macOS 14+ |
| QEMU ARM64 | ARM64, hardware accelerated (HVF) | Needs a user-installed QEMU |
| QEMU x86_64 | x86_64, emulated (TCG) | Needs a user-installed QEMU. Slow |

**ISO library:** ISOs stay where they are, like in VMware or Parallels. Unicraft never copies or moves them.
- *ISO library* in the VM manager lists ISOs you added, the contents of folders you added, and any mounted drive (for example a Ventoy stick).
- Each entry shows the architecture, read from the ISO's EFI boot loader, and which backend can boot it here.
- Choosing an ISO for a new machine picks a matching backend. An incompatible ISO is refused for an existing machine.
- Unplugged media show as *missing*. Starting a machine whose ISO is missing says so instead of failing silently.
- *Forget* only removes the list entry, never the file.

Each machine runs in its own `UnicraftVM` process and stores its data under `~/Library/Application Support/Unicraft/VMs/<name>/`. Available actions: start, ACPI shutdown, force stop, restart, pause and resume. Closing Minecraft asks running guests to shut down and forces them off after 20 seconds. macOS guests are not supported; see [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Privacy and safety

- Captured pixels never leave your Mac, and nothing is sent to other players.
- Monitor and server configuration (source kind plus app, display or VM name) is stored in the world and visible to its players.
- Layout files store geometry, capture preferences and an app, display or VM name, under `config/unicraft/`. They never store window titles, IDs, pixels, typed text or consent.
- In-world input starts directly on interaction. Native input requires macOS Accessibility permission. Desktop mode retains its separate display confirmation. Missing permission, failed checks, lost focus or a closed source end it. The mod never changes system permissions.
- macOS shows its own screen-recording indicator while capture runs.

## Development

- [Architecture and design decisions](docs/ARCHITECTURE.md)
- [Verification: what was tested and how](docs/VERIFICATION.md)
- [Roadmap](ROADMAP.md) and [Changelog](CHANGELOG.md)
- [Historical single-window diagnosis](LIVE_CAPTURE.md)

`./tests/run-native.sh` runs the CPU tests. `--live` adds capture, display-exclusion and window-management tests against disposable fixture windows. `tools/textures.py` regenerates the block textures. Unicraft is released under the [MIT License](LICENSE).
