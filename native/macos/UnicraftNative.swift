import Foundation

private let manager = WindowManager.shared

@_cdecl("unicraft_native_version")
public func version() -> Int32 { 4 }

@_cdecl("unicraft_refresh")
public func refresh() { manager.refresh() }

@_cdecl("unicraft_list")
public func listSources() -> UnsafeMutablePointer<CChar>? { strdup(manager.list()) }

@_cdecl("unicraft_open")
public func openSource(_ slot: Int32, _ id: UInt32, _ pid: Int32, _ limit: Int32, _ fps: Int32)
  -> Int32
{
  manager.open(slot, id, pid, limit, fps) ? 1 : 0
}

@_cdecl("unicraft_close")
public func closeSource(_ slot: Int32) { manager.close(slot) }

@_cdecl("unicraft_native_stop")
public func stopAll() { manager.stop() }

@_cdecl("unicraft_status")
public func status(_ slot: Int32) -> Int32 { manager.stream(slot)?.status ?? -1 }

@_cdecl("unicraft_frame_size")
public func frameSize(_ slot: Int32) -> Int64 { manager.stream(slot)?.frames.size() ?? 0 }

@_cdecl("unicraft_copy_frame")
public func copyFrame(_ slot: Int32, _ ptr: UnsafeMutableRawPointer?, _ w: Int32, _ h: Int32)
  -> Int32
{
  guard let stream = manager.stream(slot) else { return 0 }
  return copyPixels(stream.frames, ptr, w, h)
}
