import CoreVideo
import Foundation

func pixelBuffer(_ w: Int, _ h: Int, _ format: OSType = kCVPixelFormatType_32BGRA) -> CVPixelBuffer
{
  var p: CVPixelBuffer?
  precondition(CVPixelBufferCreate(nil, w, h, format, nil, &p) == 0)
  let buf = p!
  CVPixelBufferLockBaseAddress(buf, [])
  for y in 0..<h {
    let row = CVPixelBufferGetBaseAddress(buf)!.advanced(by: y * CVPixelBufferGetBytesPerRow(buf))
      .assumingMemoryBound(to: UInt8.self)
    for x in 0..<w {
      row[x * 4] = 12
      row[x * 4 + 1] = UInt8(y)
      row[x * 4 + 2] = UInt8(x)
      row[x * 4 + 3] = 255
    }
  }
  CVPixelBufferUnlockBaseAddress(buf, [])
  return buf
}
let p = UnsafeMutableRawPointer.allocate(byteCount: 128, alignment: 16)
defer { p.deallocate() }
let fb = FrameBuffer()
precondition(fb.size() == 0)
fb.update(pixelBuffer(2, 2))
fb.update(pixelBuffer(5, 3))
precondition(fb.size() == 5 << 32 | 3)
precondition(copyPixels(fb, p, 2, 2) == 0)
precondition(copyPixels(fb, p, 5, 3) == 1)
let bytes = p.assumingMemoryBound(to: UInt8.self)
for i in 0..<15 {
  precondition(
    bytes[i * 4] == i % 5 && bytes[i * 4 + 1] == i / 5 && bytes[i * 4 + 2] == 12
      && bytes[i * 4 + 3] == 255)
}
precondition(copyPixels(fb, p, 5, 3) == 0)
fb.update(pixelBuffer(5, 3, kCVPixelFormatType_32ARGB))
precondition(copyPixels(fb, p, 5, 3) == -2)
print("passed")
let transparent = pixelBuffer(2, 1)
CVPixelBufferLockBaseAddress(transparent, [])
let pixel = CVPixelBufferGetBaseAddress(transparent)!.assumingMemoryBound(to: UInt8.self)
pixel[0] = 16
pixel[1] = 32
pixel[2] = 64
pixel[3] = 128
CVPixelBufferUnlockBaseAddress(transparent, [])
fb.update(transparent)
precondition(copyPixels(fb, p, 2, 1) == 1)
precondition(bytes[0] == 128 && bytes[1] == 64 && bytes[2] == 32 && bytes[3] == 128)
print("alpha passed")
