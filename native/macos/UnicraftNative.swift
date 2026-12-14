import Foundation

private let manager = SourceManager.shared

@_cdecl("unicraft_native_version")
public func version() -> Int32 { 5 }

@_cdecl("unicraft_refresh")
public func refresh() { manager.refresh() }

@_cdecl("unicraft_list")
public func listSources() -> UnsafeMutablePointer<CChar>? { strdup(manager.list()) }

@_cdecl("unicraft_open")
public func openSource(
  _ slot: Int32, _ kind: Int32, _ id: UInt32, _ pid: Int32, _ limit: Int32, _ fps: Int32
) -> Int32 {
  manager.open(slot, kind, id, pid, limit, fps) ? 1 : 0
}

@_cdecl("unicraft_close")
public func closeSource(_ slot: Int32) { manager.close(slot) }

@_cdecl("unicraft_native_stop")
public func stopAll() { manager.stop() }

@_cdecl("unicraft_status")
public func status(_ slot: Int32) -> Int32 { manager.source(slot)?.status ?? -1 }

/// Why a slot stopped: 0 running, 1 source closed or disconnected, 2 capture error, 3 by host.
@_cdecl("unicraft_stop_reason")
public func stopReason(_ slot: Int32) -> Int32 { manager.source(slot)?.stopReason ?? 0 }

@_cdecl("unicraft_tune")
public func tune(_ slot: Int32, _ limit: Int32, _ fps: Int32) {
  guard (320...7680).contains(limit), (1...120).contains(fps) else { return }
  manager.source(slot)?.tune(limit: Int(limit), fps: fps)
}

/// Global top-left source bounds in points as x, y, w, h. Zeros when unavailable.
@_cdecl("unicraft_bounds")
public func bounds(_ slot: Int32, _ out: UnsafeMutablePointer<Double>?) {
  guard let out else { return }
  let r = manager.source(slot)?.bounds() ?? .zero
  out[0] = r.minX
  out[1] = r.minY
  out[2] = r.width
  out[3] = r.height
}

@_cdecl("unicraft_frame_size")
public func frameSize(_ slot: Int32) -> Int64 { manager.source(slot)?.frames.size() ?? 0 }

@_cdecl("unicraft_copy_frame")
public func copyFrame(_ slot: Int32, _ ptr: UnsafeMutableRawPointer?, _ w: Int32, _ h: Int32)
  -> Int32
{
  guard let stream = manager.source(slot) else { return 0 }
  return copyPixels(stream.frames, ptr, w, h)
}

@_cdecl("unicraft_open_shared")
public func openShared(_ slot: Int32, _ path: UnsafePointer<CChar>?, _ fps: Int32) -> Int32 {
  guard let path else { return 0 }
  return manager.openShared(slot, String(cString: path), fps) ? 1 : 0
}
