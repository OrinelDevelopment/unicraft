import Foundation
import ScreenCaptureKit

struct Source: Codable {
  let id: UInt32
  let pid: Int32
  let app: String
  let title: String
  let width: Int
  let height: Int
}

final class WindowManager: @unchecked Sendable {
  static let shared = WindowManager()
  private let lock = NSLock()
  private var sources: [UInt32: SCWindow] = [:]
  private var streams: [Int32: WindowStream] = [:]
  private var result = ""
  private var refreshing = false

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
        var windows = [UInt32: SCWindow]()
        var rows = [Source]()
        for w in content.windows {
          guard let owner = w.owningApplication,
            owner.processID != getpid(), w.windowLayer == 0,
            w.isOnScreen || w.title?.isEmpty == false,
            w.frame.width >= 64, w.frame.height >= 48
          else { continue }
          windows[w.windowID] = w
          rows.append(
            Source(
              id: w.windowID, pid: owner.processID, app: owner.applicationName,
              title: w.title ?? "", width: Int(w.frame.width), height: Int(w.frame.height)))
        }
        let json = String(decoding: try JSONEncoder().encode(rows), as: UTF8.self)
        lock.withLock {
          sources = windows
          result = json
        }
      } catch {
        lock.withLock {
          sources.removeAll()
          result = "error"
        }
        NSLog("[Unicraft] Window discovery failed: %@", String(describing: error))
      }
    }
  }

  func list() -> String { lock.withLock { result } }
  func stream(_ slot: Int32) -> WindowStream? { lock.withLock { streams[slot] } }

  func open(_ slot: Int32, _ id: UInt32, _ pid: Int32, _ limit: Int32, _ fps: Int32) -> Bool {
    guard (0..<6).contains(slot), (320...3840).contains(limit), (1...60).contains(fps),
      let window = lock.withLock({ sources[id] }), window.owningApplication?.processID == pid
    else { return false }
    let next = WindowStream(window, limit: Int(limit), fps: fps)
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
    for slot: Int32 in 0..<6 { close(slot) }
    lock.withLock {
      sources.removeAll()
      result = ""
    }
  }
}
