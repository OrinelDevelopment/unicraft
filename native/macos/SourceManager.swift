import CoreGraphics
import Foundation
import ScreenCaptureKit

enum SourceKind: Int32, Codable {
  case window = 0
  case display = 1
}

struct Source: Codable {
  let kind: SourceKind
  let id: UInt32
  let pid: Int32
  let app: String
  let title: String
  let width: Int
  let height: Int
  let scale: Double
  /// Human-facing app name ("DaVinci Resolve"), not the process or executable name.
  var name: String = ""
  var bundle: String = ""
}

import AppKit

/// The name people know an app by: its localized display name, then the bundle's display
/// name, then whatever ScreenCaptureKit reports.
func appDisplayName(pid: Int32, fallback: String) -> String {
  let running = NSRunningApplication(processIdentifier: pid)
  if let name = running?.localizedName, !name.isEmpty, !name.hasSuffix(".app") { return name }
  if let url = running?.bundleURL, let bundle = Bundle(url: url) {
    for key in ["CFBundleDisplayName", "CFBundleName"] {
      if let name = (bundle.localizedInfoDictionary?[key] ?? bundle.infoDictionary?[key]) as? String, !name.isEmpty {
        return name
      }
    }
    return url.deletingPathExtension().lastPathComponent
  }
  return fallback.hasSuffix(".app") ? String(fallback.dropLast(4)) : fallback
}

let slotCount: Int32 = 16

final class SourceManager: @unchecked Sendable {
  static let shared = SourceManager()
  private let lock = NSLock()
  private var windows: [UInt32: SCWindow] = [:]
  private var displays: [UInt32: SCDisplay] = [:]
  private var host: [SCRunningApplication] = []
  private var streams: [Int32: FrameSource] = [:]
  private var result = ""
  private var refreshing = false

  static func displayName(_ id: CGDirectDisplayID, _ index: Int) -> String {
    if CGDisplayIsBuiltin(id) != 0 { return "Built-in Display" }
    if CGDisplayIsInMirrorSet(id) != 0 { return "Mirrored Display \(index + 1)" }
    return "Display \(index + 1)"
  }

  func refresh() {
    guard
      lock.withLock({
        if refreshing { return false }
        refreshing = true
        result = ""
        return true
      })
    else { return }
    Task {
      defer { lock.withLock { refreshing = false } }
      do {
        let content = try await SCShareableContent.excludingDesktopWindows(
          true, onScreenWindowsOnly: false)
        var found = [UInt32: SCWindow]()
        var screens = [UInt32: SCDisplay]()
        var rows = [Source]()
        for (index, d) in content.displays.enumerated() {
          screens[d.displayID] = d
          let mode = CGDisplayCopyDisplayMode(d.displayID)
          let scale = mode.map { Double($0.pixelWidth) / Double(max(1, $0.width)) } ?? 1
          rows.append(
            Source(
              kind: .display, id: d.displayID, pid: 0, app: "macOS",
              title: Self.displayName(d.displayID, index), width: d.width, height: d.height,
              scale: scale))
        }
        for w in content.windows {
          guard let owner = w.owningApplication,
            owner.processID != getpid(), w.windowLayer == 0,
            w.isOnScreen || w.title?.isEmpty == false,
            w.frame.width >= 64, w.frame.height >= 48
          else { continue }
          found[w.windowID] = w
          var row = Source(
            kind: .window, id: w.windowID, pid: owner.processID, app: owner.applicationName,
            title: w.title ?? "", width: Int(w.frame.width), height: Int(w.frame.height),
            scale: 0)
          row.name = appDisplayName(pid: owner.processID, fallback: owner.applicationName)
          row.bundle = owner.bundleIdentifier
          rows.append(row)
        }
        let own = content.applications.filter { $0.processID == getpid() }
        let json = String(decoding: try JSONEncoder().encode(rows), as: UTF8.self)
        lock.withLock {
          windows = found
          displays = screens
          host = own
          result = json
        }
      } catch {
        lock.withLock {
          windows.removeAll()
          displays.removeAll()
          result = "error"
        }
        NSLog("[Unicraft] Source discovery failed: %@", String(describing: error))
      }
    }
  }

  func list() -> String { lock.withLock { result } }
  /// The ScreenCaptureKit stream of a slot (windows and displays), for input and control.
  func stream(_ slot: Int32) -> CaptureStream? { lock.withLock { streams[slot] as? CaptureStream } }
  func source(_ slot: Int32) -> FrameSource? { lock.withLock { streams[slot] } }

  /// A virtual machine framebuffer exported by the UnicraftVM helper.
  func openShared(_ slot: Int32, _ path: String, _ fps: Int32) -> Bool {
    guard (0..<slotCount).contains(slot), (1...120).contains(fps),
      let next = SharedStream(path: path, fps: fps)
    else { return false }
    let old = lock.withLock { streams.updateValue(next, forKey: slot) }
    old?.stop()
    Task { await next.run() }
    return true
  }

  func open(
    _ slot: Int32, _ kind: Int32, _ id: UInt32, _ pid: Int32, _ limit: Int32, _ fps: Int32
  ) -> Bool {
    guard (0..<slotCount).contains(slot), (320...7680).contains(limit), (1...120).contains(fps)
    else { return false }
    let next: CaptureStream
    switch SourceKind(rawValue: kind) {
    case .window:
      guard let window = lock.withLock({ windows[id] }),
        window.owningApplication?.processID == pid
      else { return false }
      next = CaptureStream(window: window, limit: Int(limit), fps: fps)
    case .display:
      // The host process (Minecraft) is always excluded to prevent recursive capture.
      guard let display = lock.withLock({ displays[id] }) else { return false }
      next = CaptureStream(display: display, excluding: lock.withLock { host },
        limit: Int(limit), fps: fps)
    case nil: return false
    }
    let old = lock.withLock { streams.updateValue(next, forKey: slot) }
    old?.stop()
    Task { await next.run() }
    return true
  }

  func close(_ slot: Int32) {
    let old = lock.withLock { streams.removeValue(forKey: slot) }
    old?.stop()
  }

  func stop() {
    for slot: Int32 in 0..<slotCount { close(slot) }
    lock.withLock {
      windows.removeAll()
      displays.removeAll()
      result = ""
    }
  }
}
