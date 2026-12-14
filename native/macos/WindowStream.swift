import Foundation
import ScreenCaptureKit
import CoreMedia
import CoreVideo

// One capture session per client. Serialize publication and shutdown, including
// callbacks already queued when the client exits.
final class WindowStream: NSObject, SCStreamOutput, SCStreamDelegate, @unchecked Sendable {
    static let shared = WindowStream()

    private let queue = DispatchQueue(label: "unicraft.capture")
    private let lock = NSLock()
    private var stream: SCStream?
    private var stopped = false

    private func findWindow() async throws -> SCWindow? {
        let content = try await SCShareableContent.excludingDesktopWindows(
            true, onScreenWindowsOnly: true
        )
        let requested = ProcessInfo.processInfo.environment["UNICRAFT_TERMINAL_ID"]
        let candidates = content.windows.filter {
            $0.owningApplication?.bundleIdentifier == "com.apple.Terminal" &&
            $0.isOnScreen && $0.windowLayer == 0 && !$0.frame.isEmpty
        }
        return candidates.first {
            if let requested { return String($0.windowID) == requested }
            return $0.title?.isEmpty == false
        }
    }

    func start() async throws {
        var window = try await findWindow()
        if window == nil {
            NSLog("[Unicraft] Waiting up to 30 seconds for a visible Terminal window")
            for _ in 0..<15 {
                try await Task.sleep(for: .seconds(2))
                if lock.withLock({ stopped }) { return }
                window = try await findWindow()
                if window != nil { break }
            }
        }
        guard let window else {
            NSLog("[Unicraft] No matching visible Terminal window. Capture inactive.")
            return
        }

        let filter = SCContentFilter(desktopIndependentWindow: window)
        let scale: CGFloat
        if #available(macOS 14.0, *) {
            scale = CGFloat(filter.pointPixelScale)
        } else {
            scale = 1
        }
        let config = SCStreamConfiguration()
        config.width = max(1, Int((window.frame.width * scale).rounded()))
        config.height = max(1, Int((window.frame.height * scale).rounded()))
        config.pixelFormat = kCVPixelFormatType_32BGRA
        config.minimumFrameInterval = CMTime(value: 1, timescale: 60)
        config.showsCursor = false
        config.queueDepth = 3

        let stream = SCStream(filter: filter, configuration: config, delegate: self)
        try stream.addStreamOutput(self, type: .screen, sampleHandlerQueue: queue)
        guard lock.withLock({
            guard !stopped, self.stream == nil else { return false }
            self.stream = stream
            return true
        }) else { return }

        try await stream.startCapture()
        if lock.withLock({ stopped }) {
            try await stream.stopCapture()
            return
        }
        NSLog("[Unicraft] Capturing Terminal window %u", window.windowID)
    }

    func stop() {
        let current = lock.withLock {
            stopped = true
            defer { stream = nil }
            FrameBuffer.shared.clear()
            return stream
        }
        current?.stopCapture(completionHandler: nil)
    }

    func stream(_ stream: SCStream, didStopWithError error: Error) {
        NSLog("[Unicraft] Stream stopped: %@", String(describing: error))
        stop()
    }

    func stream(
        _ stream: SCStream,
        didOutputSampleBuffer sampleBuffer: CMSampleBuffer,
        of type: SCStreamOutputType
    ) {
        guard type == .screen, sampleBuffer.isValid, sampleBuffer.dataReadiness == .ready,
              let attachments = CMSampleBufferGetSampleAttachmentsArray(
                  sampleBuffer, createIfNecessary: false
              ) as? [[SCStreamFrameInfo: Any]],
              let status = attachments.first?[.status] as? Int,
              status == SCFrameStatus.complete.rawValue,
              let buffer = sampleBuffer.imageBuffer,
              CVPixelBufferGetPixelFormatType(buffer) == kCVPixelFormatType_32BGRA
        else { return }

        lock.withLock {
            if self.stream === stream { FrameBuffer.shared.update(buffer) }
        }
    }
}
