import CoreMedia
import CoreVideo
import Foundation
import ScreenCaptureKit

final class WindowStream: NSObject, SCStreamOutput, SCStreamDelegate, @unchecked Sendable {
  let frames = FrameBuffer()
  let window: SCWindow
  let pid: Int32
  private let limit: Int
  private let fps: Int32
  private let lock = NSLock()
  private var stream: SCStream?
  private var ended = false
  private var state: Int32 = 0
  var status: Int32 { lock.withLock { state } }

  init(_ window: SCWindow, limit: Int, fps: Int32) {
    self.window = window
    self.pid = window.owningApplication!.processID
    self.limit = limit
    self.fps = fps
  }

  func bounds() -> CGRect? {
    guard
      let entries = CGWindowListCopyWindowInfo(.optionIncludingWindow, window.windowID)
        as? [[String: Any]], let info = entries.first,
      info[kCGWindowOwnerPID as String] as? Int32 == pid,
      let raw = info[kCGWindowBounds as String] as? NSDictionary,
      let rect = CGRect(dictionaryRepresentation: raw), !rect.isEmpty
    else { return nil }
    return rect
  }

  private func configuration(_ size: CGSize, scale: CGFloat) -> SCStreamConfiguration {
    let factor = min(scale, CGFloat(limit) / max(size.width, size.height))
    let config = SCStreamConfiguration()
    config.width = max(1, Int((size.width * factor).rounded()))
    config.height = max(1, Int((size.height * factor).rounded()))
    config.pixelFormat = kCVPixelFormatType_32BGRA
    config.minimumFrameInterval = CMTime(value: 1, timescale: fps)
    config.showsCursor = false
    config.queueDepth = 3
    config.backgroundColor = .clear
    if #available(macOS 14, *) {
      config.ignoreShadowsSingleWindow = true
      config.shouldBeOpaque = false
    }
    return config
  }

  // One task owns startup and configuration changes. stop() also fences queued samples.
  func run() async {
    guard var size = bounds()?.size else {
      stop()
      return
    }
    let filter = SCContentFilter(desktopIndependentWindow: window)
    let scale: CGFloat
    if #available(macOS 14, *) { scale = CGFloat(filter.pointPixelScale) } else { scale = 1 }
    let capture = SCStream(
      filter: filter, configuration: configuration(size, scale: scale), delegate: self)
    do {
      try capture.addStreamOutput(
        self, type: .screen,
        sampleHandlerQueue: DispatchQueue(label: "unicraft.capture.\(window.windowID)"))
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
      while true {
        try await Task.sleep(for: .milliseconds(500))
        if lock.withLock({ ended }) { return }
        guard let current = bounds()?.size else {
          stop()
          return
        }
        if size != current {
          try await capture.updateConfiguration(configuration(current, scale: scale))
          size = current
        }
      }
    } catch {
      if !lock.withLock({ ended }) {
        NSLog("[Unicraft] Capture failure: %@", String(describing: error))
      }
      stop()
    }
  }

  func stop() {
    let current = lock.withLock {
      ended = true
      state = -1
      defer { stream = nil }
      frames.clear()
      return stream
    }
    current?.stopCapture(completionHandler: nil)
  }

  func stream(_ stream: SCStream, didStopWithError error: Error) {
    NSLog("[Unicraft] Capture stopped: %@", String(describing: error))
    stop()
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
        state = 0
        frames.clear()
        return
      }
      frames.update(buffer)
      state = 1
    }
  }
}
