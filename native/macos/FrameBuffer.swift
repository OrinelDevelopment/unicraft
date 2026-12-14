import Foundation
import CoreVideo

final class FrameBuffer: @unchecked Sendable {
    static let shared = FrameBuffer()
    private let lock = NSLock()
    private var latest: CVPixelBuffer?

    func update(_ buffer: CVPixelBuffer) {
        lock.withLock { latest = buffer }
    }

    func clear() {
        lock.withLock { latest = nil }
    }

    func size() -> Int64 {
        lock.withLock {
            guard let latest else { return 0 }
            return Int64(CVPixelBufferGetWidth(latest)) << 32 |
                Int64(CVPixelBufferGetHeight(latest))
        }
    }

    // Transfer a strong reference to the reader. A resize between size() and
    // take() leaves the new frame available for the next render pass.
    func take(width: Int, height: Int) -> CVPixelBuffer? {
        lock.withLock {
            guard let latest, CVPixelBufferGetWidth(latest) == width,
                  CVPixelBufferGetHeight(latest) == height else { return nil }
            self.latest = nil
            return latest
        }
    }
}
