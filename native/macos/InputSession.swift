import AppKit
import ApplicationServices

func axAttribute(_ element: AXUIElement, _ key: String) -> CFTypeRef? {
  var value: CFTypeRef?
  guard AXUIElementCopyAttributeValue(element, key as CFString, &value) == .success else {
    return nil
  }
  return value
}

func axGeometry(_ window: AXUIElement) -> CGRect? {
  guard let pos = axAttribute(window, kAXPositionAttribute),
    let size = axAttribute(window, kAXSizeAttribute),
    CFGetTypeID(pos) == AXValueGetTypeID(), CFGetTypeID(size) == AXValueGetTypeID()
  else { return nil }
  var point = CGPoint.zero
  var extent = CGSize.zero
  guard AXValueGetValue(pos as! AXValue, .cgPoint, &point),
    AXValueGetValue(size as! AXValue, .cgSize, &extent)
  else { return nil }
  return CGRect(origin: point, size: extent)
}

/// One explicit, revocable input session. Called only on Minecraft's main thread.
///
/// Window sources deliver window-numbered AppKit events to the owning process after
/// validating that the captured window is that app's unique focused window.
/// Display sources never move the real cursor: the virtual pointer is hit-tested
/// against on-screen windows of other processes and events go to the window below it.
final class InputSession {
  static let shared = InputSession()
  private weak var target: CaptureStream?
  private var focusedWindow: AXUIElement?
  private var down: Int32 = 0
  private var pendingUp: (CGEvent, Int32)?
  /// Display sessions: window that received the last press (drag capture and keyboard focus).
  private var grabbed: (id: UInt32, pid: Int32, rect: CGRect)?
  private var keyPid: Int32 = 0
  /// Transient validation failures (AX timeouts, mid-animation frames) are tolerated briefly.
  private var failingSince: TimeInterval?
  static let grace: TimeInterval = 1.5

  // Keyboard events target a process. Reject a changed or ambiguous focused window.
  private func validate(_ stream: CaptureStream) -> Int32 {
    guard AXIsProcessTrusted(), CGPreflightPostEventAccess() else { return -2 }
    guard stream.status >= 0, let rect = stream.bounds() else { return -1 }
    if stream.kind == .display { return 1 }
    guard NSRunningApplication(processIdentifier: stream.pid) != nil else { return -1 }
    let app = AXUIElementCreateApplication(stream.pid)
    AXUIElementSetMessagingTimeout(app, 0.25)
    guard let value = axAttribute(app, kAXFocusedWindowAttribute),
      CFGetTypeID(value) == AXUIElementGetTypeID(),
      let windows = CGWindowListCopyWindowInfo(.optionAll, 0) as? [[String: Any]]
    else { return -3 }
    let focused = value as! AXUIElement
    // AXWindows may omit windows in other Spaces. Check the owning PID across
    // all Spaces and require a unique match for the focused AX rectangle.
    let matches = windows.filter { info in
      guard info[kCGWindowOwnerPID as String] as? Int32 == stream.pid,
        let raw = info[kCGWindowBounds as String] as? NSDictionary
      else { return false }
      return CGRect(dictionaryRepresentation: raw) == rect
    }
    guard axGeometry(focused) == rect, matches.count == 1,
      matches[0][kCGWindowNumber as String] as? UInt32 == stream.windowID,
      focusedWindow.map({ CFEqual($0, focused) }) ?? true
    else { return -3 }
    focusedWindow = focused
    return 1
  }

  func begin(_ slot: Int32) -> Int32 {
    end()
    guard let stream = SourceManager.shared.stream(slot) else { return -1 }
    let result = validate(stream)
    if result == 1 { target = stream }
    return result
  }

  func end() {
    // Pair any delivered down with an up even when Escape interrupts a drag.
    if let (up, pid) = pendingUp, NSRunningApplication(processIdentifier: pid) != nil,
      CGPreflightPostEventAccess()
    {
      up.postToPid(pid)
    }
    pendingUp = nil
    down = 0
    grabbed = nil
    keyPid = 0
    target = nil
    focusedWindow = nil
    failingSince = nil
  }

  private func mainHeight() -> CGFloat { CGDisplayBounds(CGMainDisplayID()).height }

  /// A window-numbered AppKit event retains its local offset through postToPid.
  private func make(
    _ type: NSEvent.EventType, window: UInt32, local: CGPoint, clicks: Int
  ) -> CGEvent? {
    NSEvent.mouseEvent(
      with: type, location: NSPoint(x: local.x, y: mainHeight() - local.y), modifierFlags: [],
      timestamp: ProcessInfo.processInfo.systemUptime, windowNumber: Int(window),
      context: nil, eventNumber: 1, clickCount: clicks,
      pressure: type == .leftMouseUp || type == .rightMouseUp || type == .mouseMoved ? 0 : 1)?
      .cgEvent
  }

  /// Topmost on-screen window of another process at a global point.
  private func windowAt(_ point: CGPoint) -> (id: UInt32, pid: Int32, rect: CGRect)? {
    guard let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly], 0) as? [[String: Any]]
    else { return nil }
    var display: CGDirectDisplayID = 0
    var count: UInt32 = 0
    CGGetDisplaysWithPoint(point, 1, &display, &count)
    let screen = count > 0 ? CGDisplayBounds(display) : .null
    for info in list {
      guard let pid = info[kCGWindowOwnerPID as String] as? Int32, pid != getpid(),
        let id = info[kCGWindowNumber as String] as? UInt32,
        let raw = info[kCGWindowBounds as String] as? NSDictionary,
        let rect = CGRect(dictionaryRepresentation: raw), rect.contains(point),
        (info[kCGWindowAlpha as String] as? Double ?? 1) > 0.01,
        info[kCGWindowOwnerName as String] as? String != "Window Server"
      else { continue }
      // System overlays (capture indicators, screenshot UI) span a whole display above the
      // normal window layer and do not take clicks. Skip them.
      let layer = info[kCGWindowLayer as String] as? Int ?? 0
      if layer > 0 && !screen.isNull && rect.intersection(screen).width * rect.intersection(screen).height
        >= 0.95 * screen.width * screen.height { continue }
      return (id, pid, rect)
    }
    return nil
  }

  private func pointer(
    _ stream: CaptureStream, _ kind: Int32, _ x: Double, _ y: Double, _ key: Int32
  ) -> Int32 {
    guard (0.0..<1.0).contains(x), (0.0..<1.0).contains(y), let rect = stream.bounds()
    else { return -1 }
    let global = CGPoint(x: rect.minX + x * rect.width, y: rect.minY + y * rect.height)
    // Resolve the receiving window. Window sessions always target the captured window.
    var dest: (id: UInt32, pid: Int32, rect: CGRect)
    if stream.kind == .window {
      dest = (stream.windowID, stream.pid, rect)
    } else if down != 0, let held = grabbed {
      dest = held
    } else {
      guard let hit = windowAt(global) else { return kind == 8 ? 1 : -1 }
      dest = hit
    }
    let local = CGPoint(x: global.x - dest.rect.minX, y: global.y - dest.rect.minY)
    let clicks = kind < 3 && key == 2 ? 2 : 1
    func event(_ type: NSEvent.EventType) -> CGEvent? {
      make(type, window: dest.id, local: local, clicks: clicks)
    }
    let result: CGEvent
    switch kind {
    case 1, 2:
      guard down == 0, let press = event(kind == 1 ? .leftMouseDown : .rightMouseDown),
        let release = event(kind == 1 ? .leftMouseUp : .rightMouseUp)
      else { return -1 }
      pendingUp = (release, dest.pid)
      down = kind
      grabbed = dest
      keyPid = dest.pid
      result = press
    case 5:
      guard down != 0, let drag = event(down == 1 ? .leftMouseDragged : .rightMouseDragged),
        let release = event(down == 1 ? .leftMouseUp : .rightMouseUp)
      else { return -1 }
      pendingUp = (release, dest.pid)
      result = drag
    case 6:
      guard down != 0, let up = event(down == 1 ? .leftMouseUp : .rightMouseUp) else {
        return -1
      }
      down = 0
      pendingUp = nil
      grabbed = nil
      result = up
    case 7:
      guard down == 0, let wheel = event(.mouseMoved) else { return -1 }
      // A standalone wheel event has no window number when posted to a background PID.
      wheel.type = .scrollWheel
      let dx = Double(key >> 16) / 100
      let dy = Double(Int16(truncatingIfNeeded: key)) / 100
      wheel.setIntegerValueField(.scrollWheelEventDeltaAxis1, value: Int64(dy.rounded()))
      wheel.setIntegerValueField(.scrollWheelEventDeltaAxis2, value: Int64(dx.rounded()))
      wheel.setIntegerValueField(
        .scrollWheelEventPointDeltaAxis1, value: Int64((dy * 10).rounded()))
      wheel.setIntegerValueField(
        .scrollWheelEventPointDeltaAxis2, value: Int64((dx * 10).rounded()))
      wheel.setDoubleValueField(.scrollWheelEventFixedPtDeltaAxis1, value: dy)
      wheel.setDoubleValueField(.scrollWheelEventFixedPtDeltaAxis2, value: dx)
      result = wheel
    case 8:
      // Hover. Never sent while a button is held (that is a drag).
      guard down == 0, let move = event(.mouseMoved) else { return -1 }
      result = move
    default: return -1
    }
    result.postToPid(dest.pid)
    return 1
  }

  // SDL physical scancodes to macOS virtual keycodes. Printable text uses Unicode.
  private static let codes: [Int32: CGKeyCode] = [
    4: 0, 5: 11, 6: 8, 7: 2, 8: 14, 9: 3, 10: 5, 11: 4, 12: 34, 13: 38, 14: 40, 15: 37, 16: 46,
    17: 45, 18: 31, 19: 35, 20: 12, 21: 15, 22: 1, 23: 17, 24: 32, 25: 9, 26: 13, 27: 7, 28: 16,
    29: 6,
    30: 18, 31: 19, 32: 20, 33: 21, 34: 23, 35: 22, 36: 26, 37: 28, 38: 25, 39: 29,
    40: 36, 41: 53, 42: 51, 43: 48, 44: 49, 45: 27, 46: 24, 47: 33, 48: 30, 49: 42, 50: 42,
    51: 41, 52: 39, 53: 50, 54: 43, 55: 47, 56: 44,
    58: 122, 59: 120, 60: 99, 61: 118, 62: 96, 63: 97, 64: 98, 65: 100, 66: 101, 67: 109,
    68: 103, 69: 111,
    73: 114, 74: 115, 75: 116, 76: 117, 77: 119, 78: 121,
    79: 124, 80: 123, 81: 125, 82: 126,
  ]

  private func keyboard(_ pid: Int32, _ kind: Int32, _ key: Int32) -> Int32 {
    // Display sessions have no keyboard target until something was clicked: drop, don't end.
    guard pid > 0 else { return 0 }
    let code: CGKeyCode
    var chars: [UniChar] = []
    if kind == 3 {
      guard key >= 32, let scalar = Unicode.Scalar(UInt32(key)),
        !CharacterSet.controlCharacters.contains(scalar)
      else { return -1 }
      chars = Array(String(scalar).utf16)
      code = 0
    } else {
      guard let mapped = Self.codes[key & 65535] else { return -1 }
      code = mapped
    }
    guard let down = CGEvent(keyboardEventSource: nil, virtualKey: code, keyDown: true),
      let up = CGEvent(keyboardEventSource: nil, virtualKey: code, keyDown: false)
    else { return -1 }
    var flags: CGEventFlags = []
    if kind == 4 {
      let modifiers = key >> 16
      if modifiers & 3 != 0 { flags.insert(.maskShift) }
      if modifiers & 192 != 0 { flags.insert(.maskControl) }
      if modifiers & 768 != 0 { flags.insert(.maskAlternate) }
      if modifiers & 3072 != 0 { flags.insert(.maskCommand) }
    }
    for event in [down, up] {
      event.flags = flags
      if !chars.isEmpty {
        event.keyboardSetUnicodeString(stringLength: chars.count, unicodeString: chars)
      }
      event.postToPid(pid)
    }
    return 1
  }

  // Check only role and geometry. Never read a field's text or selection.
  private func focusedText(_ stream: CaptureStream, _ u: Double, _ v: Double) -> Int32 {
    let pid = stream.kind == .window ? stream.pid : keyPid
    guard pid > 0, let bounds = stream.bounds() else { return 0 }
    let app = AXUIElementCreateApplication(pid)
    AXUIElementSetMessagingTimeout(app, 0.04)
    guard let value = axAttribute(app, kAXFocusedUIElementAttribute),
      CFGetTypeID(value) == AXUIElementGetTypeID() else { return 0 }
    let field = value as! AXUIElement
    let point = CGPoint(x: bounds.minX + u * bounds.width, y: bounds.minY + v * bounds.height)
    guard let role = axAttribute(field, kAXRoleAttribute) as? String,
      role == kAXTextFieldRole || role == kAXTextAreaRole || role == kAXComboBoxRole,
      let rect = axGeometry(field), rect.contains(point)
    else { return 0 }
    return 1
  }

  /// 1 delivered, 0 dropped during a transient validation failure, negative ends the session.
  func send(_ slot: Int32, _ kind: Int32, _ x: Double, _ y: Double, _ key: Int32) -> Int32 {
    guard let stream = target, stream === SourceManager.shared.stream(slot) else { return -1 }
    let result = validate(stream)
    if result == -3 {
      let now = ProcessInfo.processInfo.systemUptime
      let since = failingSince ?? now
      failingSince = since
      if now - since < Self.grace { return 0 }
    }
    guard result == 1 else {
      end()
      return result
    }
    failingSince = nil
    switch kind {
    case 1, 2, 5, 6, 7, 8:
      return pointer(stream, kind, x, y, key)
    case 9:
      return focusedText(stream, x, y)
    case 3, 4:
      return keyboard(stream.kind == .window ? stream.pid : keyPid, kind, key)
    default: return -1
    }
  }
}

@_cdecl("unicraft_input")
public func input(_ slot: Int32, _ kind: Int32, _ x: Double, _ y: Double, _ key: Int32) -> Int32 {
  guard Thread.isMainThread else { return -1 }
  switch kind {
  case 0: return InputSession.shared.begin(slot)
  case -1:
    InputSession.shared.end()
    return 1
  default: return InputSession.shared.send(slot, kind, x, y, key)
  }
}
