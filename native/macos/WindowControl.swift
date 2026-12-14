import AppKit
import ApplicationServices

/// Native window management through the Accessibility API. Every call is a direct user
/// action in Unicraft and requires the host's existing Accessibility authorization.
/// Results: 1 done, 0 nothing to do, -1 unavailable, -2 not authorized.
final class WindowControl {
  static let shared = WindowControl()
  private var minimized: [UInt32: AXUIElement] = [:]
  private var zoomed: [UInt32: CGRect] = [:]
  /// Elements found by a unique frame match. Reused while their frame still matches.
  private var known: [UInt32: AXUIElement] = [:]

  enum Op: Int32 {
    case resize = 1, minimize, restore, maximize, close, raise
  }

  /// The AX element whose frame uniquely matches the captured window.
  private func element(_ stream: CaptureStream) -> AXUIElement? {
    if let held = minimized[stream.windowID] { return held }
    guard let rect = stream.bounds() else { return nil }
    // A cached element was uniquely matched to this window earlier and stays valid while the
    // window lives, even mid-resize when CG and AX frames briefly disagree.
    if let cached = known[stream.windowID], axGeometry(cached) != nil { return cached }
    let app = AXUIElementCreateApplication(stream.pid)
    AXUIElementSetMessagingTimeout(app, 0.3)
    // AXWindows can be empty for windows that join all Spaces; also consult children,
    // the focused and the main window. Identity is decided by a unique frame match.
    var candidates = axAttribute(app, kAXWindowsAttribute) as? [AXUIElement] ?? []
    for child in axAttribute(app, kAXChildrenAttribute) as? [AXUIElement] ?? []
    where axAttribute(child, kAXRoleAttribute) as? String == kAXWindowRole {
      candidates.append(child)
    }
    for key in [kAXFocusedWindowAttribute, kAXMainWindowAttribute] {
      if let value = axAttribute(app, key), CFGetTypeID(value) == AXUIElementGetTypeID() {
        candidates.append(value as! AXUIElement)
      }
    }
    var unique = [AXUIElement]()
    for c in candidates where axGeometry(c) == rect && !unique.contains(where: { CFEqual($0, c) }) {
      unique.append(c)
    }
    guard unique.count == 1 else { return nil }
    known[stream.windowID] = unique[0]
    return unique[0]
  }

  private func set(_ window: AXUIElement, _ key: String, _ value: Any) -> Bool {
    var point = value as? CGPoint ?? .zero
    var size = value as? CGSize ?? .zero
    let ax: AXValue?
    if value is CGPoint {
      ax = AXValueCreate(.cgPoint, &point)
    } else if value is CGSize {
      ax = AXValueCreate(.cgSize, &size)
    } else {
      return AXUIElementSetAttributeValue(window, key as CFString, value as CFTypeRef) == .success
    }
    guard let ax else { return false }
    return AXUIElementSetAttributeValue(window, key as CFString, ax) == .success
  }

  /// Visible frame of the screen holding most of `rect`, in global top-left coordinates.
  private func visibleFrame(for rect: CGRect) -> CGRect? {
    let height = CGDisplayBounds(CGMainDisplayID()).height
    let screens = NSScreen.screens
    let best = screens.max { a, b in
      flip(a.frame, height).intersection(rect).area < flip(b.frame, height).intersection(rect).area
    }
    return best.map { flip($0.visibleFrame, height) }
  }

  private func flip(_ r: CGRect, _ height: CGFloat) -> CGRect {
    CGRect(x: r.minX, y: height - r.maxY, width: r.width, height: r.height)
  }

  /// `edges` for resize: bit 0 left, bit 1 top. Those edges move; the opposite ones stay.
  func perform(_ slot: Int32, _ op: Int32, _ width: Double, _ height: Double, _ edges: Int32)
    -> Int32
  {
    guard Thread.isMainThread, let op = Op(rawValue: op),
      let stream = SourceManager.shared.stream(slot), stream.kind == .window
    else { return -1 }
    guard AXIsProcessTrusted() else { return -2 }
    guard let window = element(stream) else { return -1 }
    let id = stream.windowID
    switch op {
    case .resize:
      guard width.isFinite, height.isFinite, let old = stream.bounds() else { return -1 }
      let size = CGSize(width: max(80, width.rounded()), height: max(60, height.rounded()))
      guard set(window, kAXSizeAttribute, size) else { return -1 }
      // Apps may clamp; anchor using the size they actually accepted.
      let applied = axGeometry(window)?.size ?? size
      if edges & 3 != 0 {
        let origin = CGPoint(
          x: edges & 1 != 0 ? old.maxX - applied.width : old.minX,
          y: edges & 2 != 0 ? old.maxY - applied.height : old.minY)
        _ = set(window, kAXPositionAttribute, origin)
      }
      zoomed[id] = nil
      return 1
    case .minimize:
      guard set(window, kAXMinimizedAttribute, kCFBooleanTrue!) else { return -1 }
      minimized[id] = window
      return 1
    case .restore:
      if let held = minimized.removeValue(forKey: id) {
        return set(held, kAXMinimizedAttribute, kCFBooleanFalse!) ? 1 : -1
      }
      guard let previous = zoomed.removeValue(forKey: id) else { return 0 }
      let ok = set(window, kAXPositionAttribute, previous.origin)
        && set(window, kAXSizeAttribute, previous.size)
      return ok ? 1 : -1
    case .maximize:
      // Fill the visible frame of the window's screen without entering a fullscreen Space.
      guard let rect = stream.bounds(), let frame = visibleFrame(for: rect) else { return -1 }
      if zoomed[id] == nil { zoomed[id] = rect }
      let ok = set(window, kAXPositionAttribute, frame.origin)
        && set(window, kAXSizeAttribute, frame.size)
      return ok ? 1 : -1
    case .close:
      guard let button = axAttribute(window, kAXCloseButtonAttribute),
        CFGetTypeID(button) == AXUIElementGetTypeID()
      else { return -1 }
      forget(id)
      // Closing destroys the element mid-call, which some apps report as an error.
      let result = AXUIElementPerformAction(button as! AXUIElement, kAXPressAction as CFString)
      return [.success, .invalidUIElement, .cannotComplete].contains(result) ? 1 : -1
    case .raise:
      // Orders the window within its app without activating the app (Minecraft keeps focus).
      return AXUIElementPerformAction(window, kAXRaiseAction as CFString) == .success ? 1 : -1
    }
  }

  func forget(_ id: UInt32) {
    known[id] = nil
    minimized[id] = nil
    zoomed[id] = nil
  }
}

extension CGRect {
  fileprivate var area: CGFloat { isNull ? 0 : width * height }
}

@_cdecl("unicraft_manage")
public func manage(_ slot: Int32, _ op: Int32, _ w: Double, _ h: Double, _ edges: Int32) -> Int32
{
  WindowControl.shared.perform(slot, op, w, h, edges)
}
