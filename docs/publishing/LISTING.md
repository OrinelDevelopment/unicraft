# Store listing (Modrinth and CurseForge)

Use this text when creating the projects. Gallery images and the 512 px icon are in this folder.

**Name:** Unicraft

**Summary** (under 250 characters):
Live macOS windows, whole displays and real Linux virtual machines inside Minecraft: place, resize and control them in your world, mount them on in-game monitors, or turn the game window into your Mac desktop.

**Requirements** (put these at the top of the description):
- **macOS 14 or newer.** On Windows and Linux the mod loads but its client features stay off; servers of any OS can host the hardware blocks.
- Minecraft 26.4 with Fabric Loader 0.20.1 or newer, Fabric API and Fabric Language Kotlin.
- Optional: QEMU (for example from Homebrew) for x86_64 virtual machines.

**Description:** use README.md from "Windows, displays and virtual machines" onward. Keep the "Privacy and safety" section unchanged.

| Field | Modrinth | CurseForge |
| --- | --- | --- |
| Categories | Technology, Utility, Decoration | Technology, Utility & QoL, Cosmetic |
| Loader | Fabric | Fabric |
| Game version | 26.4 | 26.4 |
| Environment | Client: required. Server: optional (needed for the hardware blocks) | Client and server |
| License | MIT | MIT License |
| Source | https://github.com/OrinelDevelopment/unicraft | same |
| Issues | https://github.com/OrinelDevelopment/unicraft/issues | same |
| Dependencies | Fabric API (required), Fabric Language Kotlin (required) | same |

**Gallery:**

| File | Caption |
| --- | --- |
| `gallery-1-vm-in-world.png` | A virtual machine and a captured window in the world |
| `gallery-2-hardware.png` | Unicraft Computer, Monitor, Keyboard, Mouse and Server |
| `gallery-3-manager.png` | The manager: real app names and icons |
| `gallery-4-linux-vm.png` | Alpine Linux running under Apple Virtualization |

**Review notes** (CurseForge and Modrinth may ask):
- The JAR contains two native binaries, both built from source in this repository by `native/build.sh`:
  - `native/macos/libunicraft.dylib`: screen capture, input and window management via the public macOS APIs.
  - `native/macos/UnicraftVM`: the virtual machine helper, ad-hoc signed with the virtualization entitlement.
- The mod sends no network traffic.
- Screen recording, Accessibility input and window control each need macOS permission and explicit in-game consent. Captured content stays on the player's Mac.
