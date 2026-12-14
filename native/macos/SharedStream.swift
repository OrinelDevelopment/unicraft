import CoreVideo
import Foundation

/// Common surface of every capture slot: ScreenCaptureKit streams and VM framebuffers.
protocol FrameSource: AnyObject {
  var frames: FrameBuffer { get }
  var status: Int32 { get }
  var stopReason: Int32 { get }
  func bounds() -> CGRect?
  func tune(limit: Int, fps: Int32)
  func stop()
}

/// Reads a virtual machine's framebuffer exported by the UnicraftVM helper through a shared
/// memory file (seqlock header + BGRA rows) and feeds the same frame buffer as captures.
final class SharedStream: FrameSource, @unchecked Sendable {
  let frames = FrameBuffer()
  private let lock = NSLock()
  private var pointer: UnsafeMutableRawPointer?
  private var length = 0
  private var fps: Int32
  private var ended = false
  private var state: Int32 = 0
  private var reason: Int32 = 0
  private var size = CGSize.zero
  private var pool: CVPixelBufferPool?
  private var poolSize = CGSize.zero
  var status: Int32 { lock.withLock { state } }
  var stopReason: Int32 { lock.withLock { reason } }

  init?(path: String, fps: Int32) {
    let fd = open(path, O_RDONLY)
    guard fd >= 0 else { return nil }
    var info = stat()
    guard fstat(fd, &info) == 0, info.st_size > 64 else { close(fd); return nil }
    let map = mmap(nil, Int(info.st_size), PROT_READ, MAP_SHARED, fd, 0)
    close(fd)
    guard let map, map != MAP_FAILED, map.load(as: UInt32.self) == 0x46_4D_56_55 else { return nil }
    pointer = map
    length = Int(info.st_size)
    self.fps = fps
  }

  func bounds() -> CGRect? {
    lock.withLock { ended ? nil : CGRect(origin: .zero, size: size == .zero ? CGSize(width: 1, height: 1) : size) }
  }

  func tune(limit: Int, fps: Int32) { lock.withLock { self.fps = fps } }

  private func buffer(_ w: Int, _ h: Int) -> CVPixelBuffer? {
    if pool == nil || poolSize != CGSize(width: w, height: h) {
      let attributes: [CFString: Any] = [
        kCVPixelBufferPixelFormatTypeKey: kCVPixelFormatType_32BGRA,
        kCVPixelBufferWidthKey: w, kCVPixelBufferHeightKey: h,
      ]
      pool = nil
      CVPixelBufferPoolCreate(nil, nil, attributes as CFDictionary, &pool)
      poolSize = CGSize(width: w, height: h)
    }
    var out: CVPixelBuffer?
    guard let pool, CVPixelBufferPoolCreatePixelBuffer(nil, pool, &out) == kCVReturnSuccess else { return nil }
    return out
  }

  func run() async {
    var last: UInt32 = 0
    while true {
      let interval = lock.withLock { ended ? -1 : 1.0 / Double(max(1, fps)) }
      if interval < 0 { return }
      try? await Task.sleep(for: .seconds(interval))
      guard let base = pointer else { return }
      let seq = base.load(fromByteOffset: 4, as: UInt32.self)
      if seq == last || seq & 1 == 1 { continue }
      OSMemoryBarrier()
      let w = Int(base.load(fromByteOffset: 8, as: UInt32.self))
      let h = Int(base.load(fromByteOffset: 12, as: UInt32.self))
      let stride = Int(base.load(fromByteOffset: 16, as: UInt32.self))
      guard w > 0, h > 0, stride >= w * 4, 64 + stride * h <= length, let pixels = buffer(w, h) else { continue }
      CVPixelBufferLockBaseAddress(pixels, [])
      let dst = CVPixelBufferGetBaseAddress(pixels)!
      let dstStride = CVPixelBufferGetBytesPerRow(pixels)
      for row in 0..<h {
        memcpy(dst + row * dstStride, base + 64 + row * stride, w * 4)
      }
      CVPixelBufferUnlockBaseAddress(pixels, [])
      OSMemoryBarrier()
      // Discard if the writer started another frame during the copy.
      if base.load(fromByteOffset: 4, as: UInt32.self) != seq { continue }
      last = seq
      lock.withLock {
        if ended { return }
        size = CGSize(width: w, height: h)
        frames.update(pixels)
        state = 1
      }
    }
  }

  func stop() {
    lock.withLock {
      if !ended { reason = 3 }
      ended = true
      state = -1
      frames.clear()
    }
  }

  deinit {
    if let pointer { munmap(pointer, length) }
  }
}
