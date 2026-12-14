import AppKit
import ApplicationServices

// Called only on Minecraft's main thread. A weak session cannot survive slot reuse.
final class WindowInput {
  static let shared = WindowInput()
  private weak var target: WindowStream?
  private var focusedWindow: AXUIElement?

  private func attribute(_ element: AXUIElement, _ key: String) -> CFTypeRef? {
    var value: CFTypeRef?
    guard AXUIElementCopyAttributeValue(element, key as CFString, &value) == .success else {
      return nil
    }
    return value
  }

  private func geometry(_ window: AXUIElement) -> CGRect? {
    guard let pos = attribute(window, kAXPositionAttribute),
      let size = attribute(window, kAXSizeAttribute),
      CFGetTypeID(pos) == AXValueGetTypeID(), CFGetTypeID(size) == AXValueGetTypeID()
    else { return nil }
    var point = CGPoint.zero
    var extent = CGSize.zero
    guard AXValueGetValue(pos as! AXValue, .cgPoint, &point),
      AXValueGetValue(size as! AXValue, .cgSize, &extent)
    else { return nil }
    return CGRect(origin: point, size: extent)
  }

  // Keyboard events target a process. Reject a changed or ambiguous focused window.
  private func validate(_ stream: WindowStream) -> Int32 {
    guard AXIsProcessTrusted(), CGPreflightPostEventAccess() else { return -2 }
    guard stream.status == 1, let rect = stream.bounds() else { return -1 }
    let app = AXUIElementCreateApplication(stream.pid)
    AXUIElementSetMessagingTimeout(app, 0.12)
    guard let value = attribute(app, kAXFocusedWindowAttribute),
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
    guard geometry(focused) == rect, matches.count == 1,
      matches[0][kCGWindowNumber as String] as? UInt32 == stream.window.windowID,
      focusedWindow.map({ CFEqual($0, focused) }) ?? true
    else { return -3 }
    focusedWindow = focused
    return 1
  }

  func begin(_ slot: Int32) -> Int32 {
    end()
    guard let stream = WindowManager.shared.stream(slot) else { return -1 }
    let result = validate(stream)
    if result == 1 { target = stream }
    return result
  }

  private var down: Int32 = 0
  private var pendingUp: CGEvent?

  func end() {
    // Pair any delivered down with an up even when Escape interrupts a drag.
    if let target, let pendingUp, target.bounds() != nil, CGPreflightPostEventAccess() {
      pendingUp.postToPid(target.pid)
    }
    pendingUp = nil
    down = 0
    target = nil
    focusedWindow = nil
  }

  private func pointer(
    _ stream: WindowStream, _ kind: Int32, _ x: Double, _ y: Double, _ key: Int32
  ) -> Int32 {
    guard (0.0..<1.0).contains(x), (0.0..<1.0).contains(y), let rect = stream.bounds()
    else { return -1 }
    // A window-numbered AppKit event retains its local offset through postToPid.
    let point = NSPoint(
      x: x * rect.width, y: CGDisplayBounds(CGMainDisplayID()).height - y * rect.height)
    func make(_ type: NSEvent.EventType) -> CGEvent? {
      NSEvent.mouseEvent(
        with: type, location: point, modifierFlags: [],
        timestamp: ProcessInfo.processInfo.systemUptime, windowNumber: Int(stream.window.windowID),
        context: nil, eventNumber: 1, clickCount: kind < 3 && key == 2 ? 2 : 1,
        pressure: type == .leftMouseUp || type == .rightMouseUp ? 0 : 1)?.cgEvent
    }
    let event: CGEvent
    switch kind {
    case 1, 2:
      guard down == 0, let press = make(kind == 1 ? .leftMouseDown : .rightMouseDown),
        let release = make(kind == 1 ? .leftMouseUp : .rightMouseUp)
      else { return -1 }
      pendingUp = release
      down = kind
      event = press
    case 5:
      guard down != 0, let drag = make(down == 1 ? .leftMouseDragged : .rightMouseDragged),
        let release = make(down == 1 ? .leftMouseUp : .rightMouseUp)
      else { return -1 }
      pendingUp = release
      event = drag
    case 6:
      guard down != 0, let up = make(down == 1 ? .leftMouseUp : .rightMouseUp) else { return -1 }
      down = 0
      pendingUp = nil
      event = up
    case 7:
      guard down == 0, let wheel = make(.mouseMoved) else { return -1 }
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
      event = wheel
    default: return -1
    }
    event.postToPid(stream.pid)
    return 1
  }

  // SDL physical scancodes to macOS virtual keycodes. Printable text uses Unicode.
  private static let codes: [Int32: CGKeyCode] = [
    4: 0, 5: 11, 6: 8, 7: 2, 8: 14, 9: 3, 10: 5, 11: 4, 12: 34, 13: 38, 14: 40, 15: 37, 16: 46,
    17: 45, 18: 31, 19: 35, 20: 12, 21: 15, 22: 1, 23: 17, 24: 32, 25: 9, 26: 13, 27: 7, 28: 16,
    29: 6,
    30: 18, 31: 19, 32: 20, 33: 21, 34: 23, 35: 22, 36: 26, 37: 28, 38: 25, 39: 29,
    40: 36, 42: 51, 43: 48, 44: 49, 45: 27, 46: 24, 47: 33, 48: 30, 49: 42, 50: 42,
    51: 41, 52: 39, 53: 50, 54: 43, 55: 47, 56: 44, 74: 115, 75: 116, 76: 117, 77: 119, 78: 121,
    79: 124, 80: 123, 81: 125, 82: 126,
  ]

  func send(_ slot: Int32, _ kind: Int32, _ x: Double, _ y: Double, _ key: Int32) -> Int32 {
    guard let stream = target, stream === WindowManager.shared.stream(slot) else { return -1 }
    let result = validate(stream)
    guard result == 1 else {
      end()
      return result
    }
    switch kind {
    case 1, 2, 5, 6, 7:
      return pointer(stream, kind, x, y, key)
    case 3, 4:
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
        event.postToPid(stream.pid)
      }
    default: return -1
    }
    return 1
  }
}

@_cdecl("unicraft_input")
public func input(_ slot: Int32, _ kind: Int32, _ x: Double, _ y: Double, _ key: Int32) -> Int32 {
  guard Thread.isMainThread else { return -1 }
  switch kind {
  case 0: return WindowInput.shared.begin(slot)
  case -1:
    WindowInput.shared.end()
    return 1
  default: return WindowInput.shared.send(slot, kind, x, y, key)
  }
}
