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
  private let descriptor: Int32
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
    var magic: UInt32 = 0
    guard fstat(fd, &info) == 0, info.st_size > 64, info.st_size <= 64 + 7680 * 4320 * 4,
          pread(fd, &magic, 4, 0) == 4, magic == 0x46_4D_56_55 else {
      close(fd)
      return nil
    }
    descriptor = fd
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

  // A helper can exit or truncate its output mid-read. pread reports a short read
  // where an mmap access could raise SIGBUS inside the game process.
  private func copy(_ pixels: CVPixelBuffer, _ w: Int, _ h: Int, _ stride: Int) -> Bool {
    guard CVPixelBufferLockBaseAddress(pixels, []) == kCVReturnSuccess else { return false }
    defer { CVPixelBufferUnlockBaseAddress(pixels, []) }
    guard let dst = CVPixelBufferGetBaseAddress(pixels) else { return false }
    let pitch = CVPixelBufferGetBytesPerRow(pixels)
    if pitch == stride {
      return pread(descriptor, dst, stride * h, 64) == stride * h
    }
    guard pitch >= w * 4 else { return false }
    for row in 0..<h {
      if pread(descriptor, dst + row * pitch, w * 4, off_t(64 + row * stride)) != w * 4 { return false }
    }
    return true
  }

  func run() async {
    var last: UInt32 = 0
    var header = [UInt32](repeating: 0, count: 5)
    while true {
      let interval = lock.withLock { ended ? -1 : 1.0 / Double(max(1, fps)) }
      if interval < 0 { return }
      try? await Task.sleep(for: .seconds(interval))
      guard header.withUnsafeMutableBytes({ pread(descriptor, $0.baseAddress, 20, 0) }) == 20,
            header[0] == 0x46_4D_56_55 else { break }
      let seq = header[1]
      if seq == last || seq & 1 == 1 { continue }
      let w = Int(header[2]), h = Int(header[3]), stride = Int(header[4])
      guard (1...7680).contains(w), (1...4320).contains(h), stride >= w * 4,
            stride <= (length - 64) / h else { break }
      guard let pixels = buffer(w,h) else { continue }
      guard copy(pixels,w,h,stride) else { break }
      var after: UInt32 = 0
      guard pread(descriptor, &after, 4, 4) == 4 else { break }
      if after != seq { continue }
      last = seq
      lock.withLock {
        if ended { return }
        size = CGSize(width:w,height:h)
        frames.update(pixels)
        state = 1
      }
    }
    lock.withLock { if !ended { ended = true; reason = 2; state = -1; frames.clear() } }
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
    close(descriptor)
  }
}
