import CoreMedia
import CoreVideo
import Foundation
import ScreenCaptureKit

/// One ScreenCaptureKit stream for a window or a display. Both kinds share the frame
/// buffer and transfer path. Only the content filter and geometry source differ.
final class CaptureStream: NSObject, SCStreamOutput, SCStreamDelegate, FrameSource, @unchecked Sendable {
  let frames = FrameBuffer()
  let kind: SourceKind
  let window: SCWindow?
  let displayID: CGDirectDisplayID
  let pid: Int32
  let windowID: UInt32
  private let filter: SCContentFilter
  private let lock = NSLock()
  private var limit: Int
  private var fps: Int32
  private var stream: SCStream?
  private var ended = false
  private var retune = false
  private var state: Int32 = 0
  private var reason: Int32 = 0
  var status: Int32 { lock.withLock { state } }
  /// 0 none, 1 source closed or disconnected, 2 capture error, 3 stopped by the host.
  var stopReason: Int32 { lock.withLock { reason } }

  init(window: SCWindow, limit: Int, fps: Int32) {
    kind = .window
    self.window = window
    displayID = 0
    pid = window.owningApplication!.processID
    windowID = window.windowID
    filter = SCContentFilter(desktopIndependentWindow: window)
    self.limit = limit
    self.fps = fps
  }

  init(display: SCDisplay, excluding: [SCRunningApplication], limit: Int, fps: Int32) {
    kind = .display
    window = nil
    displayID = display.displayID
    pid = 0
    windowID = 0
    filter = SCContentFilter(display: display, excludingApplications: excluding, exceptingWindows: [])
    self.limit = limit
    self.fps = fps
  }

  /// Global top-left coordinates in points. Nil once the window or display disappears.
  func bounds() -> CGRect? {
    switch kind {
    case .window:
      guard
        let entries = CGWindowListCopyWindowInfo(.optionIncludingWindow, windowID)
          as? [[String: Any]], let info = entries.first,
        info[kCGWindowOwnerPID as String] as? Int32 == pid,
        let raw = info[kCGWindowBounds as String] as? NSDictionary,
        let rect = CGRect(dictionaryRepresentation: raw), !rect.isEmpty
      else { return nil }
      return rect
    case .display:
      guard CGDisplayIsActive(displayID) != 0 || CGDisplayIsAsleep(displayID) != 0 else {
        return nil
      }
      let rect = CGDisplayBounds(displayID)
      return rect.isEmpty ? nil : rect
    }
  }

  private func pixelScale() -> CGFloat {
    if kind == .display, let mode = CGDisplayCopyDisplayMode(displayID), mode.width > 0 {
      return CGFloat(mode.pixelWidth) / CGFloat(mode.width)
    }
    if #available(macOS 14, *) { return CGFloat(filter.pointPixelScale) }
    return 1
  }

  private func configuration(_ size: CGSize) -> SCStreamConfiguration {
    let (limit, fps) = lock.withLock { (self.limit, self.fps) }
    let factor = min(pixelScale(), CGFloat(limit) / max(size.width, size.height))
    let config = SCStreamConfiguration()
    config.width = max(1, Int((size.width * factor).rounded()))
    config.height = max(1, Int((size.height * factor).rounded()))
    config.pixelFormat = kCVPixelFormatType_32BGRA
    config.minimumFrameInterval = CMTime(value: 1, timescale: fps)
    config.showsCursor = false
    config.queueDepth = 3
    config.colorSpaceName = CGColorSpace.sRGB
    if kind == .window {
      config.backgroundColor = .clear
      if #available(macOS 14, *) {
        config.ignoreShadowsSingleWindow = true
        config.shouldBeOpaque = false
      }
    }
    return config
  }

  /// Adaptive quality: applied in place without recreating the stream.
  func tune(limit: Int, fps: Int32) {
    lock.withLock {
      if self.limit != limit || self.fps != fps {
        self.limit = limit
        self.fps = fps
        retune = true
      }
    }
  }

  // One task owns startup and configuration changes. stop() also fences queued samples.
  func run() async {
    guard var size = bounds()?.size else {
      finish(1)
      return
    }
    let capture = SCStream(filter: filter, configuration: configuration(size), delegate: self)
    do {
      try capture.addStreamOutput(
        self, type: .screen,
        sampleHandlerQueue: DispatchQueue(label: "unicraft.capture.\(windowID).\(displayID)"))
      guard
        lock.withLock({
          if ended { return false }
          stream = capture
          return true
        })
      else { return }
      try await capture.startCapture()
      if lock.withLock({ ended }) {
        try await capture.stopCapture()
        return
      }
      var scale = pixelScale()
      while true {
        try await Task.sleep(for: .milliseconds(250))
        if lock.withLock({ ended }) { return }
        guard let current = bounds()?.size else {
          finish(1)
          return
        }
        let nextScale = pixelScale()
        let changed = lock.withLock {
          defer { retune = false }
          return retune
        }
        if size != current || scale != nextScale || changed {
          try await capture.updateConfiguration(configuration(current))
          size = current
          scale = nextScale
        }
      }
    } catch {
      if !lock.withLock({ ended }) {
        NSLog("[Unicraft] Capture failure: %@", String(describing: error))
      }
      finish(2)
    }
  }

  private func finish(_ why: Int32) {
    let current = lock.withLock {
      if !ended { reason = why }
      ended = true
      state = -1
      defer { stream = nil }
      frames.clear()
      return stream
    }
    current?.stopCapture(completionHandler: nil)
  }

  func stop() { finish(3) }

  func stream(_ stream: SCStream, didStopWithError error: Error) {
    NSLog("[Unicraft] Capture stopped: %@", String(describing: error))
    finish(bounds() == nil ? 1 : 2)
  }

  func stream(
    _ stream: SCStream, didOutputSampleBuffer sample: CMSampleBuffer, of type: SCStreamOutputType
  ) {
    guard type == .screen, sample.isValid,
      let attachments = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: false)
        as? [[SCStreamFrameInfo: Any]],
      let code = attachments.first?[.status] as? Int,
      let status = SCFrameStatus(rawValue: code)
    else { return }
    lock.withLock {
      guard self.stream === stream else { return }
      if status == .idle { return }
      guard status == .complete, sample.dataReadiness == .ready, let buffer = sample.imageBuffer,
        CVPixelBufferGetPixelFormatType(buffer) == kCVPixelFormatType_32BGRA
      else {
        // Blank or suspended frames (minimized windows, sleeping displays) keep the last image.
        if status != .blank && status != .suspended { frames.clear() }
        state = 0
        return
      }
      frames.update(buffer)
      state = 1
    }
  }
}
