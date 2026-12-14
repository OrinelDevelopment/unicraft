import AppKit

// Display capture with host exclusion. This process plays the role of Minecraft:
// it owns a magenta window that must never appear in its own display capture.
// Frames stay in memory; nothing from the user's screen is written to disk.
let app = NSApplication.shared
app.setActivationPolicy(.regular)
let probe = NSWindow(
  contentRect: NSRect(x: 200, y: 200, width: 320, height: 240), styleMask: [.borderless],
  backing: .buffered, defer: false)
probe.backgroundColor = NSColor(srgbRed: 1, green: 0, blue: 1, alpha: 1)
probe.level = .floating
probe.title = "Unicraft host probe"
probe.orderFrontRegardless()

func check(_ ok: Bool, _ message: String) {
  if !ok {
    print("FAIL", message)
    exit(1)
  }
}

_ = Task { @MainActor in
  try await Task.sleep(for: .seconds(1))
  let manager = SourceManager.shared
  manager.refresh()
  for _ in 0..<80 where manager.list().isEmpty { try await Task.sleep(for: .milliseconds(100)) }
  let rows = try JSONDecoder().decode([Source].self, from: Data(manager.list().utf8))
  let displays = rows.filter { $0.kind == .display }
  print("displays", displays.map { "\($0.title) \($0.width)x\($0.height)@\($0.scale)" })
  check(!displays.isEmpty, "no displays")
  check(rows.allSatisfy { $0.kind == .display || $0.pid != getpid() }, "host window listed")
  // The display holding the probe window.
  let probeNumber = CGDirectDisplayID(
    (probe.screen?.deviceDescription[NSDeviceDescriptionKey("NSScreenNumber")] as? NSNumber)?
      .uint32Value ?? CGMainDisplayID())
  guard let target = displays.first(where: { $0.id == probeNumber }) else {
    check(false, "probe display missing")
    return
  }
  check(manager.open(0, 1, target.id, 0, 7680, 10), "open display")
  let stream = manager.stream(0)!
  var pixels = [UInt8]()
  var w = 0
  var h = 0
  for _ in 0..<100 {
    try await Task.sleep(for: .milliseconds(50))
    let size = stream.frames.size()
    if size == 0 { continue }
    w = Int(size >> 32)
    h = Int(truncatingIfNeeded: size & 0xffff_ffff)
    pixels = [UInt8](repeating: 0, count: w * h * 4)
    if pixels.withUnsafeMutableBytes({ copyPixels(stream.frames, $0.baseAddress, Int32(w), Int32(h)) }) == 1 {
      break
    }
    pixels = []
  }
  check(!pixels.isEmpty, "no display frame")
  let bounds = stream.bounds()!
  print("frame", w, h, "points", Int(bounds.width), Int(bounds.height), "scale", Double(w) / bounds.width)
  check(abs(Double(w) / bounds.width - target.scale) < 0.01, "Retina scale not preserved")
  // Probe center in global top-left points, then in frame pixels.
  let mainHeight = CGDisplayBounds(CGMainDisplayID()).height
  let cx = probe.frame.midX - bounds.minX
  let cy = (mainHeight - probe.frame.midY) - bounds.minY
  let px = Int(cx / bounds.width * Double(w))
  let py = Int(cy / bounds.height * Double(h))
  var magenta = 0
  for dy in stride(from: -40, through: 40, by: 10) {
    for dx in stride(from: -40, through: 40, by: 10) {
      let i = ((py + dy) * w + (px + dx)) * 4
      if pixels[i] > 230 && pixels[i + 1] < 30 && pixels[i + 2] > 230 { magenta += 1 }
    }
  }
  var colors = Set<UInt32>()
  for i in stride(from: 0, to: pixels.count, by: 4 * 997) {
    colors.insert(UInt32(pixels[i]) << 16 | UInt32(pixels[i + 1]) << 8 | UInt32(pixels[i + 2]))
  }
  print("host pixels in capture", magenta, "of 81; distinct sampled colors", colors.count)
  check(magenta == 0, "host window leaked into display capture")
  check(colors.count > 4, "display frame looks empty")
  // Adaptive tuning reconfigures in place.
  stream.tune(limit: 640, fps: 5)
  var tuned = 0
  for _ in 0..<60 {
    try await Task.sleep(for: .milliseconds(100))
    let size = stream.frames.size()
    if size != 0 && Int(size >> 32) <= 640 { tuned = Int(size >> 32); break }
  }
  print("tuned width", tuned)
  check(tuned > 0, "tune did not apply")
  manager.close(0)
  check(stream.status == -1 && stream.stopReason == 3, "close")
  manager.stop()
  print("display passed")
  exit(0)
}
app.run()
