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
      let windows = CGWindowListCopyWindowInfo(.optionAll, 0) as? [[String:Any]]
    else { return -3 }
    let focused = value as! AXUIElement
    // AXWindows may omit windows in other Spaces. Check the owning PID across
    // all Spaces and require a unique match for the focused AX rectangle.
    let matches = windows.filter { info in
      guard info[kCGWindowOwnerPID as String] as? Int32 == stream.pid,
            let raw = info[kCGWindowBounds as String] as? NSDictionary else { return false }
      return CGRect(dictionaryRepresentation:raw) == rect
    }
    guard geometry(focused) == rect, matches.count == 1,
          matches[0][kCGWindowNumber as String] as? UInt32 == stream.window.windowID,
          focusedWindow.map({ CFEqual($0,focused) }) ?? true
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

  func end() { target = nil; focusedWindow = nil }

  func send(_ slot: Int32, _ kind: Int32, _ x: Double, _ y: Double, _ key: Int32) -> Int32 {
    guard let stream = target, stream === WindowManager.shared.stream(slot) else { return -1 }
    let result = validate(stream)
    guard result == 1 else {
      end()
      return result
    }
    switch kind {
    case 1, 2:
      guard (0.0..<1.0).contains(x), (0.0..<1.0).contains(y), let rect = stream.bounds()
      else { return -1 }
      // NSEvent encodes a window-numbered event relative to the upper left
      // after flipping Cocoa Y. Mutating CGEvent.location loses that offset.
      let point = NSPoint(
        x: x * rect.width, y: CGDisplayBounds(CGMainDisplayID()).height - y * rect.height)
      let types: [NSEvent.EventType] =
        kind == 1 ? [.leftMouseDown, .leftMouseUp] : [.rightMouseDown, .rightMouseUp]
      let pair = types.compactMap { type in
        NSEvent.mouseEvent(
          with: type, location: point, modifierFlags: [],
          timestamp: ProcessInfo.processInfo.systemUptime,
          windowNumber: Int(stream.window.windowID), context: nil, eventNumber: 1,
          clickCount: key == 2 ? 2 : 1,
          pressure: 1)?.cgEvent
      }
      guard pair.count == 2 else { return -1 }
      for event in pair { event.postToPid(stream.pid) }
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
        // SDL scancodes for return, backspace, tab, forward delete and arrows.
        let codes: [Int32: CGKeyCode] = [
          40: 36, 42: 51, 43: 48, 76: 117, 79: 124, 80: 123, 81: 125, 82: 126,
        ]
        guard let mapped = codes[key] else { return -1 }
        code = mapped
      }
      guard let down = CGEvent(keyboardEventSource: nil, virtualKey: code, keyDown: true),
        let up = CGEvent(keyboardEventSource: nil, virtualKey: code, keyDown: false)
      else { return -1 }
      for event in [down, up] {
        event.flags = []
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
