import AppKit

_ = NSApplication.shared
let testManager = SourceManager.shared
testManager.refresh()
for _ in 0..<80 where testManager.list().isEmpty { try await Task.sleep(for: .milliseconds(100)) }
let list = try JSONDecoder().decode([Source].self, from: Data(testManager.list().utf8))
for i: Int32 in 0...1 {
  let source = list.first { $0.kind == .window && $0.pid == Int32(CommandLine.arguments[Int(i) + 1]) }!
  precondition(testManager.open(i, 0, source.id, source.pid, 640, i == 0 ? 15 : 5))
}
let dst = malloc(640 * 640 * 4)!
var sizes = Set<Int64>()
var colors = [Set<UInt32>(), Set<UInt32>()]
var received = [0, 0]
let start = Date()
while Date().timeIntervalSince(start) < 8.5 {
  try await Task.sleep(for: .milliseconds(15))
  for i: Int32 in 0...1 {
    let size = frameSize(i)
    if size == 0 { continue }
    if i == 0 { sizes.insert(size) }
    let w = Int32(size >> 32)
    let h = Int32(truncatingIfNeeded: size)
    precondition(w <= 640 && h <= 640)
    if copyFrame(i, dst, w, h) == 1 {
      received[Int(i)] += 1
      colors[Int(i)].insert(dst.load(fromByteOffset: Int(w * h * 2 + w * 2), as: UInt32.self))
    }
  }
}
print("samples", received)
precondition(received[1] > 0 && received[1] <= 46)
print("size count", sizes.count, "color counts", colors.map { $0.count })
precondition(sizes.count > 1 && colors.allSatisfy { $0.count > 1 })
testManager.close(0)
precondition(status(0) == -1 && status(1) == 1)
testManager.stop()
free(dst)
