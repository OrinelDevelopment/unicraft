import Foundation
import ScreenCaptureKit
import CoreGraphics
import ImageIO
import UniformTypeIdentifiers

enum WindowCapture {
    static func capture(windowID: UInt32) async throws {
        let content = try await SCShareableContent
            .excludingDesktopWindows(
                true,
                onScreenWindowsOnly: true
            )

        guard let window = content.windows.first(
            where: { $0.windowID == windowID }
        ) else {
            print("[Unicraft] Window not found")
            return
        }

        let filter = SCContentFilter(
            desktopIndependentWindow: window
        )

        let config = SCStreamConfiguration()
        config.width = Int(window.frame.width * 2)
        config.height = Int(window.frame.height * 2)
        config.showsCursor = false

        let image = try await SCScreenshotManager.captureImage(
            contentFilter: filter,
            configuration: config
        )

        let url = FileManager.default.homeDirectoryForCurrentUser
            .appendingPathComponent("unicraft-test.png")

        guard let destination = CGImageDestinationCreateWithURL(
            url as CFURL,
            UTType.png.identifier as CFString,
            1,
            nil
        ) else {
            return
        }

        CGImageDestinationAddImage(destination, image, nil)

        if CGImageDestinationFinalize(destination) {
            print("[Unicraft] Screenshot saved: \(url.path)")
        }
    }
}
