# Unicraft development

Each stage has a build and test gate. Local development targets Minecraft 26.4 and macOS.

- [x] Package the matching JNI library and load it without checkout paths.
- [x] Isolate streams and buffers, enumerate windows and follow size changes.
- [x] Manage in-world panels through a keyboard-accessible screen. Save layouts per world.
- [ ] Gate targeted mouse and keyboard events behind session consent and system authorization.
- [ ] Exercise the packaged mod, Xcode build, input, persistence and resource cleanup.
