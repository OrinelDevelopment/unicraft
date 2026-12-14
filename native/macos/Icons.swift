import Accelerate
import AppKit

/// Renders an app's icon (pid > 0) or an SF Symbol (white) into straight-alpha RGBA,
/// `size`×`size`, rows top first. 1 on success.
@_cdecl("unicraft_icon")
public func renderIcon(
  _ pid: Int32, _ symbol: UnsafePointer<CChar>?, _ size: Int32, _ out: UnsafeMutableRawPointer?
) -> Int32 {
  guard let out, (8...256).contains(size) else { return 0 }
  var image: NSImage?
  var template = false
  if pid > 0 {
    image = NSRunningApplication(processIdentifier: pid)?.icon
  } else if let symbol {
    image = NSImage(systemSymbolName: String(cString: symbol), accessibilityDescription: nil)?
      .withSymbolConfiguration(.init(pointSize: CGFloat(size) * 0.7, weight: .medium))
    template = true
  }
  guard let image else { return 0 }
  let s = Int(size)
  memset(out, 0, s * s * 4)
  guard let context = CGContext(data: out, width: s, height: s, bitsPerComponent: 8, bytesPerRow: s * 4,
    space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
  else { return 0 }
  NSGraphicsContext.saveGraphicsState()
  NSGraphicsContext.current = NSGraphicsContext(cgContext: context, flipped: false)
  // Aspect fit, centred.
  let extent = image.size
  let fit = min(CGFloat(s) / max(extent.width, 1), CGFloat(s) / max(extent.height, 1))
  let w = extent.width * fit
  let h = extent.height * fit
  let rect = NSRect(x: (CGFloat(s) - w) / 2, y: (CGFloat(s) - h) / 2, width: w, height: h)
  image.draw(in: rect, from: .zero, operation: .sourceOver, fraction: 1)
  if template {
    NSColor.white.setFill()
    rect.insetBy(dx: -2, dy: -2).fill(using: .sourceAtop)
  }
  NSGraphicsContext.restoreGraphicsState()
  // Minecraft's GUI blends straight alpha.
  var buffer = vImage_Buffer(data: out, height: UInt(s), width: UInt(s), rowBytes: s * 4)
  vImageUnpremultiplyData_RGBA8888(&buffer, &buffer, vImage_Flags(kvImageNoFlags))
  return 1
}
