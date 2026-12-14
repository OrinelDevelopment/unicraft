import Foundation
import CoreVideo
import Accelerate

@_cdecl("unicraft_frame_size")
public func unicraftFrameSize() -> Int64 {
    FrameBuffer.shared.size()
}

@_cdecl("unicraft_copy_frame")
public func unicraftCopyFrame(
    _ destination: UnsafeMutableRawPointer?,
    _ width: Int32,
    _ height: Int32
) -> Int32 {

    guard let destination, width > 0, height > 0 else { return -2 }
    let w = Int(width)
    let h = Int(height)
    guard let buffer = FrameBuffer.shared.take(width: w, height: h) else { return 0 }
    guard CVPixelBufferGetPixelFormatType(buffer) == kCVPixelFormatType_32BGRA,
          CVPixelBufferGetBytesPerRow(buffer) >= w * 4 else { return -2 }

    guard CVPixelBufferLockBaseAddress(
        buffer, .readOnly
    ) == kCVReturnSuccess else {
        return -2
    }

    defer {
        CVPixelBufferUnlockBaseAddress(
            buffer, .readOnly
        )
    }

    guard let source =
        CVPixelBufferGetBaseAddress(buffer)
    else {
        return -2
    }

    var src = vImage_Buffer(
        data: source,
        height: UInt(h),
        width: UInt(w),
        rowBytes: CVPixelBufferGetBytesPerRow(buffer)
    )

    var dst = vImage_Buffer(
        data: destination,
        height: UInt(h),
        width: UInt(w),
        rowBytes: w * 4
    )

    let map: [UInt8] = [2, 1, 0, 3]

    let result = vImagePermuteChannels_ARGB8888(
        &src,
        &dst,
        map,
        vImage_Flags(kvImageNoFlags)
    )

    return result == 0 ? 1 : -2
}
