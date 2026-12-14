import AppKit
import UniformTypeIdentifiers

/// Lets the user pick installation media or a kernel. Runs modally on the main thread;
/// Unicraft never reads files the user did not choose.
@_cdecl("unicraft_choose_file")
public func chooseFile(_ title: UnsafePointer<CChar>?) -> UnsafeMutablePointer<CChar>? {
  choose(title, directories: false)
}

/// Picks a folder (for example an ISO collection or a Ventoy stick) to scan.
@_cdecl("unicraft_choose_directory")
public func chooseDirectory(_ title: UnsafePointer<CChar>?) -> UnsafeMutablePointer<CChar>? {
  choose(title, directories: true)
}

private func choose(_ title: UnsafePointer<CChar>?, directories: Bool) -> UnsafeMutablePointer<CChar>? {
  guard Thread.isMainThread else { return nil }
  let panel = NSOpenPanel()
  panel.title = title.map { String(cString: $0) } ?? "Choose a file"
  panel.canChooseFiles = !directories
  panel.canChooseDirectories = directories
  panel.allowsMultipleSelection = false
  panel.directoryURL = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask).first
  NSApp.activate(ignoringOtherApps: true)
  guard panel.runModal() == .OK, let url = panel.url else { return nil }
  return strdup(url.path)
}
