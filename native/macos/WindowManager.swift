import Foundation
import ScreenCaptureKit

enum WindowManager {
    static func listWindows() async throws {
        let content = try await SCShareableContent
            .excludingDesktopWindows(
                true,
                onScreenWindowsOnly: true
            )
        
        for window in content.windows {
            let title = window.title ?? "Untitled"
            let app = window.owningApplication?
                .applicationName ?? "Unknown"
            
            print(
                "[Unicraft] \(window.windowID): \(app) - \(title)"
            )
        }
    }
}
