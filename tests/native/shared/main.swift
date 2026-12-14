import Foundation

// SharedStream (VM framebuffer) without a guest: write frames the way the helper does and
// check that the reader delivers complete, correctly sized frames and ignores torn writes.
func check(_ ok: Bool, _ message: String) {
  if !ok { print("FAIL", message); exit(1) }
}
let path = NSTemporaryDirectory() + "unicraft-shared-\(getpid()).frames"
defer { unlink(path) }
let capacity = 64 + 320 * 200 * 4
let fd = open(path, O_RDWR | O_CREAT | O_TRUNC, 0o600)
check(fd >= 0 && ftruncate(fd, off_t(capacity)) == 0, "create")
let base = mmap(nil, capacity, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0)!
close(fd)
base.storeBytes(of: UInt32(0x46_4D_56_55), as: UInt32.self)
func frame(_ seq: UInt32, _ w: Int, _ h: Int, _ blue: UInt8) {
  base.storeBytes(of: seq | 1, toByteOffset: 4, as: UInt32.self)
  for i in 0..<(w * h) {
    let p = base + 64 + i * 4
    p.storeBytes(of: blue, as: UInt8.self)
    (p + 3).storeBytes(of: 255, as: UInt8.self)
  }
  base.storeBytes(of: UInt32(w), toByteOffset: 8, as: UInt32.self)
  base.storeBytes(of: UInt32(h), toByteOffset: 12, as: UInt32.self)
  base.storeBytes(of: UInt32(w * 4), toByteOffset: 16, as: UInt32.self)
  base.storeBytes(of: seq &+ 1 & ~1, toByteOffset: 4, as: UInt32.self)
}
let sharedManager = SourceManager.shared
check(!sharedManager.openShared(0, "/nonexistent", 30), "missing file rejected")
frame(2, 320, 200, 200)
check(sharedManager.openShared(0, path, 60), "open")
let dst = malloc(320 * 200 * 4)!
var got = 0
for _ in 0..<50 where got == 0 {
  try await Task.sleep(for: .milliseconds(20))
  if frameSize(0) == Int64(320) << 32 | 200, copyFrame(0, dst, 320, 200) == 1 { got = 1 }
}
check(got == 1 && status(0) == 1, "first frame")
// BGRA → RGBA: blue 200 ends up in byte 2.
check(dst.load(fromByteOffset: 2, as: UInt8.self) == 200, "channel order")
// A resize and an in-progress (odd) sequence: the reader waits for the complete frame.
base.storeBytes(of: UInt32(5), toByteOffset: 4, as: UInt32.self)
try await Task.sleep(for: .milliseconds(100))
check(frameSize(0) == 0, "torn frame ignored")
frame(6, 160, 100, 50)
var resized = false
for _ in 0..<50 where !resized {
  try await Task.sleep(for: .milliseconds(20))
  resized = frameSize(0) == Int64(160) << 32 | 100
}
check(resized, "resize followed")
check(truncate(path, 0) == 0, "simulate writer truncation")
for _ in 0..<50 where status(0) >= 0 { try await Task.sleep(for: .milliseconds(20)) }
check(status(0) == -1, "truncated framebuffer stopped without SIGBUS")
sharedManager.close(0)
check(status(0) == -1, "closed")
print("shared passed")
