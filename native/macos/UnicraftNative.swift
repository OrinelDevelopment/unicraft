import Foundation

@_cdecl("unicraft_native_version")
public func unicraftNativeVersion() -> Int32 { 2 }

@_cdecl("unicraft_native_init")
public func unicraftNativeInit() -> Int32 {
    Task {
        do {
            try await WindowStream.shared.start()
        } catch {
            NSLog("[Unicraft] Capture failed: %@", String(describing: error))
            WindowStream.shared.stop()
        }
    }
    return 0
}

@_cdecl("unicraft_native_stop")
public func unicraftNativeStop() {
    WindowStream.shared.stop()
}
