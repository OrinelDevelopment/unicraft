import AppKit

final class Surface: NSView {
  var count = 0
  var clicks = 0
  var keys = 0
  override var acceptsFirstResponder: Bool { true }
  override func acceptsFirstMouse(for event: NSEvent?) -> Bool { true }
  override func mouseDragged(with event: NSEvent) {
    print("drag", event.locationInWindow)
    fflush(stdout)
  }
  override func mouseUp(with event: NSEvent) {
    print("up", event.locationInWindow)
    fflush(stdout)
  }
  override func scrollWheel(with event: NSEvent) {
    print("scroll", event.scrollingDeltaY, event.locationInWindow)
    fflush(stdout)
  }
  override func performKeyEquivalent(with event: NSEvent) -> Bool {
    if event.modifierFlags.contains(.command) {
      print("shortcut", event.keyCode)
      fflush(stdout)
      return true
    }
    return false
  }
  var hovered = false
  override func mouseMoved(with event: NSEvent) {
    if !hovered { print("hover", event.locationInWindow); fflush(stdout) }
    hovered = true
  }
  override func mouseDown(with event: NSEvent) {
    clicks += 1
    report()
  }
  override func keyDown(with event: NSEvent) {
    if event.modifierFlags.contains(.command) && event.keyCode == 0 { print("Command-A") }
    if event.characters == "g" { print("test text matched") }
    keys += 1
    report()
  }
  func report() {
    print("clicks=\(clicks) keys=\(keys)")
    fflush(stdout)
  }
  override func draw(_ dirty: NSRect) {
    (count % 5 < 3 ? NSColor.systemTeal : NSColor.systemIndigo).setFill()
    bounds.fill()
    ("\(window!.title)   \(count)" as NSString).draw(
      at: NSPoint(x: 20, y: 60),
      withAttributes: [.font: NSFont.boldSystemFont(ofSize: 30), .foregroundColor: NSColor.white])
  }
}
let app = NSApplication.shared
app.setActivationPolicy(.regular)
let w = NSWindow(
  contentRect: NSRect(x: Int(CommandLine.arguments[2])!, y: 200, width: 420, height: 220),
  styleMask: [.titled, .closable, .resizable, .miniaturizable], backing: .buffered, defer: false)
w.collectionBehavior = [.canJoinAllSpaces]
w.acceptsMouseMovedEvents = true
if CommandLine.arguments.contains("float") { w.level = .floating }
w.title = CommandLine.arguments[1]
let surface = Surface()
w.contentView = surface
w.makeKeyAndOrderFront(nil)
w.makeFirstResponder(surface)
let center = NotificationCenter.default
for (name, label) in [
  (NSWindow.didEndLiveResizeNotification, "resized"), (NSWindow.didResizeNotification, "size"),
  (NSWindow.didMiniaturizeNotification, "minimized"), (NSWindow.didDeminiaturizeNotification, "restored"),
  (NSWindow.willCloseNotification, "closed"),
] {
  center.addObserver(forName: name, object: w, queue: .main) { _ in
    print(label, Int(w.frame.width), Int(w.frame.height), Int(w.frame.minX), Int(w.frame.minY))
    fflush(stdout)
    if label == "closed" { exit(0) }
  }
}
print(w.windowNumber)
fflush(stdout)
Timer.scheduledTimer(
  withTimeInterval: CommandLine.arguments.contains("fast") ? 0.025 : 0.5, repeats: true
) { _ in
  surface.count += 1
  surface.needsDisplay = true
  if CommandLine.arguments.contains("resize") && surface.count % 6 == 0 {
    w.setContentSize(NSSize(width: surface.count % 12 == 0 ? 420 : 540, height: 220))
  }
}
app.run()
