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
  styleMask: [.titled, .closable, .resizable], backing: .buffered, defer: false)
w.collectionBehavior = [.canJoinAllSpaces]
w.title = CommandLine.arguments[1]
let surface = Surface()
w.contentView = surface
w.makeKeyAndOrderFront(nil)
w.makeFirstResponder(surface)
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
