import AppKit

// Native window management against one disposable fixture window (argument: its PID).
_ = NSApplication.shared
func check(_ ok: Bool, _ message: String) {
  if !ok {
    print("FAIL", message)
    exit(1)
  }
}
let pid = Int32(CommandLine.arguments[1])!
let testManager = SourceManager.shared
testManager.refresh()
for _ in 0..<80 where testManager.list().isEmpty { try await Task.sleep(for: .milliseconds(100)) }
let rows = try JSONDecoder().decode([Source].self, from: Data(testManager.list().utf8))
let source = rows.first { $0.kind == .window && $0.pid == pid }!
check(testManager.open(0, 0, source.id, pid, 1280, 10), "open")
let stream = testManager.stream(0)!
let control = WindowControl.shared
func settle() async throws { try await Task.sleep(for: .milliseconds(700)) }
func frame() -> CGRect { stream.bounds() ?? .zero }
try await settle()
let start = frame()
print("start", start)
let r0 = control.perform(0, 1, 600, 320, 0); print("resize code", r0, AXIsProcessTrusted()); check(r0 == 1, "resize")
try await settle()
print("resized", frame())
check(frame().size == CGSize(width: 600, height: 320) && frame().origin == start.origin, "resize anchor")
let right = frame().maxX
let bottom = frame().maxY
check(control.perform(0, 1, 500, 280, 3) == 1, "resize from top-left")
try await settle()
print("left/top", frame())
check(abs(frame().maxX - right) < 1 && abs(frame().maxY - bottom) < 1 && frame().width == 500, "opposite edges fixed")
let before = frame()
check(control.perform(0, 4, 0, 0, 0) == 1, "maximize")
try await settle()
print("maximized", frame())
check(frame().width > before.width && frame().height > before.height, "maximize grew")
check(control.perform(0, 3, 0, 0, 0) == 1, "restore zoom")
try await settle()
print("restored", frame())
check(frame() == before, "restore frame")
check(control.perform(0, 6, 0, 0, 0) == 1, "raise")
check(control.perform(0, 2, 0, 0, 0) == 1, "minimize")
try await Task.sleep(for: .seconds(1.2))
check(control.perform(0, 3, 0, 0, 0) == 1, "deminimize")
try await Task.sleep(for: .seconds(1.2))
check(stream.bounds() != nil, "window survives minimize")
let closeCode = control.perform(0, 5, 0, 0, 0); print("close code", closeCode); check(closeCode == 1, "close")
try await Task.sleep(for: .seconds(1))
check(stream.bounds() == nil, "closed window gone")
try await settle()
print("stop reason", stream.stopReason, "status", stream.status)
check(stream.status == -1 && stream.stopReason == 1, "close detected as source closed")
testManager.stop()
print("control passed")
