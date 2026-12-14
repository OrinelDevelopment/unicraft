import AppKit
import Foundation

/// QEMU backend: x86_64 emulation (TCG) or aarch64 (HVF) when the user has QEMU installed.
/// QEMU runs headless; frames come from QMP `screendump` (PPM) into the shared framebuffer
/// and input goes through QMP `input-send-event` with an absolute USB tablet.
final class QemuHost {
  let arch: String
  var process: Process?
  var qmp: Int32 = -1
  var shared: SharedFrames?
  var timer: Timer?
  var buttons = 0
  private var heldKeys = [String]()
  private let captureGate = DispatchSemaphore(value: 1)
  let qmpQueue = DispatchQueue(label: "unicraft.qmp")

  init(arch: String) { self.arch = arch }

  static func binary(_ arch: String) -> String? {
    for dir in ["/opt/homebrew/bin", "/usr/local/bin", "/opt/local/bin"] {
      let path = "\(dir)/qemu-system-\(arch)"
      if FileManager.default.isExecutableFile(atPath: path) { return path }
    }
    return nil
  }

  static func firmware(_ name: String) -> String? {
    for dir in ["/opt/homebrew/share/qemu", "/usr/local/share/qemu", "/opt/local/share/qemu"] {
      let path = "\(dir)/\(name)"
      if FileManager.default.fileExists(atPath: path) { return path }
    }
    return nil
  }

  func launch() {
    guard let exe = Self.binary(arch) else { fail("QEMU (qemu-system-\(arch)) is not installed") }
    let socket = file("qmp.sock").path
    try? FileManager.default.removeItem(atPath: socket)
    var args = ["-m", "\(config.memoryMB)", "-smp", "\(max(1, config.cpus))", "-display", "none",
      "-qmp", "unix:\(socket),server=on,wait=off", "-serial", "file:\(file("console.log").path)",
      "-device", "qemu-xhci", "-device", "usb-tablet", "-device", "usb-kbd",
      "-netdev", "user,id=net0", "-device", "virtio-net-pci,netdev=net0", "-name", config.name,
      // Unicraft reads this to clean up QEMU if the helper itself is killed.
      "-pidfile", file("qemu.pid").path]
    if arch == "aarch64" {
      guard let code = Self.firmware("edk2-aarch64-code.fd") else { fail("QEMU EDK2 firmware missing") }
      args += ["-machine", "virt", "-cpu", "host", "-accel", "hvf", "-bios", code, "-device", "virtio-gpu-pci"]
    } else {
      args += ["-machine", "q35", "-accel", "tcg", "-vga", "std"]
    }
    if let disk = config.disk { args += ["-drive", "file=\(disk),format=raw,if=virtio"] }
    if let iso = config.iso {
      if arch == "aarch64" {
        args += ["-drive", "file=\(iso),media=cdrom,readonly=on,if=none,id=cd", "-device", "usb-storage,drive=cd"]
      } else {
        // SeaBIOS boots most reliably from an AHCI CD-ROM; try it before the disk.
        args += ["-drive", "file=\(iso),media=cdrom,readonly=on", "-boot", "order=dc"]
      }
    }
    let p = Process()
    p.executableURL = URL(fileURLWithPath: exe)
    p.arguments = args
    p.standardOutput = FileHandle.nullDevice
    p.standardError = try? FileHandle(forWritingTo: { FileManager.default.createFile(atPath: file("qemu.log").path, contents: nil); return file("qemu.log") }())
    p.terminationHandler = { proc in
      emit(["event": "state", "state": proc.terminationStatus == 0 ? "stopped" : "error",
        "detail": "qemu exited (\(proc.terminationStatus))"])
      exit(proc.terminationStatus == 0 ? 0 : 3)
    }
    do { try p.run() } catch { fail("qemu: \(error.localizedDescription)") }
    process = p
    shared = SharedFrames(file("display.frames"))
    for _ in 0..<50 where qmp < 0 {
      Thread.sleep(forTimeInterval: 0.1)
      qmp = connect(socket)
    }
    guard qmp >= 0 else { p.terminate(); fail("QMP connection failed") }
    _ = request(["execute": "qmp_capabilities"])
    emit(["event": "window", "id": 0, "pid": getpid(), "frames": file("display.frames").path])
    emit(["event": "state", "state": "running", "detail": "qemu \(arch)"])
    let fps = Double(max(1, min(config.fps ?? 15, 30)))
    timer = Timer.scheduledTimer(withTimeInterval: 1 / fps, repeats: true) { _ in
      guard self.captureGate.wait(timeout: .now()) == .success else { return }
      self.qmpQueue.async { defer { self.captureGate.signal() }; self.capture() }
    }
  }

  private func connect(_ path: String) -> Int32 {
    let fd = socket(AF_UNIX, SOCK_STREAM, 0)
    guard fd >= 0 else { return -1 }
    var addr = sockaddr_un()
    addr.sun_family = sa_family_t(AF_UNIX)
    withUnsafeMutableBytes(of: &addr.sun_path) { raw in
      let bytes = Array(path.utf8.prefix(raw.count - 1))
      raw.copyBytes(from: bytes + [0])
    }
    let ok = withUnsafePointer(to: &addr) {
      $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { Darwin.connect(fd, $0, socklen_t(MemoryLayout<sockaddr_un>.size)) }
    }
    if ok != 0 { close(fd); return -1 }
    _ = readLine(fd)  // greeting
    return fd
  }

  private func readLine(_ fd: Int32) -> String {
    var data = [UInt8]()
    var byte: UInt8 = 0
    while read(fd, &byte, 1) == 1 {
      if byte == 10 { break }
      data.append(byte)
    }
    return String(decoding: data, as: UTF8.self)
  }

  /// One request, skipping asynchronous events until the return or error line.
  @discardableResult
  func request(_ object: [String: Any]) -> [String: Any]? {
    guard qmp >= 0, let data = try? JSONSerialization.data(withJSONObject: object) else { return nil }
    let line = data + Data([10])
    _ = line.withUnsafeBytes { write(qmp, $0.baseAddress, line.count) }
    for _ in 0..<64 {
      let reply = readLine(qmp)
      if reply.isEmpty { return nil }
      guard let json = try? JSONSerialization.jsonObject(with: Data(reply.utf8)) as? [String: Any] else { continue }
      if json["event"] != nil { continue }
      return json
    }
    return nil
  }

  private func capture() {
    let path = file("screen.ppm").path
    guard request(["execute": "screendump", "arguments": ["filename": path]])?["return"] != nil,
      let data = FileManager.default.contents(atPath: path)
    else { return }
    // Binary PPM: "P6\n<w> <h>\n255\n" then RGB triplets.
    var fields: [Int] = []
    var index = 2
    var token = ""
    while fields.count < 3 && index < data.count {
      let c = data[index]
      index += 1
      if c == 35 { while index < data.count && data[index] != 10 { index += 1 }; continue }
      if c == 32 || c == 10 || c == 13 || c == 9 {
        if !token.isEmpty { fields.append(Int(token) ?? 0); token = "" }
      } else { token.append(Character(UnicodeScalar(c))) }
    }
    guard fields.count == 3, fields[0] > 0, fields[1] > 0, data.count >= index + fields[0] * fields[1] * 3 else { return }
    shared?.writeRGB(data, offset: index, width: fields[0], height: fields[1])
  }

  // Absolute tablet: 0...32767 on both axes.
  private func abs(_ u: Double, _ v: Double) -> [[String: Any]] {
    [["type": "abs", "data": ["axis": "x", "value": Int(u * 32767)]],
     ["type": "abs", "data": ["axis": "y", "value": Int(v * 32767)]]]
  }

  private func send(_ events: [[String: Any]]) {
    qmpQueue.async { self.request(["execute": "input-send-event", "arguments": ["events": events]]) }
  }

  // macOS virtual keycode → QEMU qcode (US layout).
  static let qcodes: [Int: String] = {
    var map: [Int: String] = [
      56: "shift", 60: "shift_r", 59: "ctrl", 62: "ctrl_r", 58: "alt", 61: "alt_r",
      55: "meta_l", 54: "meta_r", 57: "caps_lock", 114: "insert", 76: "kp_enter", 10: "less",
      36: "ret", 48: "tab", 49: "spc", 51: "backspace", 53: "esc", 117: "delete",
      123: "left", 124: "right", 125: "down", 126: "up", 115: "home", 119: "end", 116: "pgup", 121: "pgdn",
      122: "f1", 120: "f2", 99: "f3", 118: "f4", 96: "f5", 97: "f6", 98: "f7", 100: "f8", 101: "f9", 109: "f10",
      103: "f11", 111: "f12", 24: "equal", 27: "minus", 30: "bracket_right", 33: "bracket_left", 39: "apostrophe",
      41: "semicolon", 42: "backslash", 43: "comma", 44: "slash", 47: "dot", 50: "grave_accent"]
    let letters = "asdfhgzxcv bqweryt123465"
    for (i, c) in letters.enumerated() where c != " " { map[i] = String(c) }
    for (code, c) in [(25, "9"), (26, "7"), (28, "8"), (29, "0"), (31, "o"), (32, "u"), (34, "i"), (35, "p"),
      (37, "l"), (38, "j"), (40, "k"), (45, "n"), (46, "m")] { map[code] = c }
    return map
  }()

  private func edge(_ name: String, _ down: Bool) {
    qmpQueue.async {
      let event: [String:Any] = ["type":"key","data":["down":down,"key":["type":"qcode","data":name]]]
      self.request(["execute":"input-send-event","arguments":["events":[event]]])
      usleep(12_000)
    }
  }

  func handle(_ command: [String: Any], _ op: String) {
    let u = command["u"] as? Double ?? 0
    let v = command["v"] as? Double ?? 0
    switch op {
    case "edge":
      guard let name = Self.qcodes[command["code"] as? Int ?? -1],
            let down = command["down"] as? Bool else { return }
      if down {
        if heldKeys.contains(name) { return }
        heldKeys.append(name)
      } else {
        heldKeys.removeAll { $0 == name }
      }
      edge(name, down)
    case "reset":
      for name in heldKeys.reversed() { edge(name, false) }
      heldKeys.removeAll()
      if buttons != 0 {
        send([["type":"btn","data":["down":false,"button":buttons == 2 ? "right" : "left"]]])
        buttons = 0
      }
    case "stop": qmpQueue.async { self.request(["execute": "system_powerdown"]) }
    case "kill": process?.terminate()
    case "pause": qmpQueue.async { self.request(["execute": "stop"]); emit(["event": "state", "state": "paused", "detail": ""]) }
    case "resume": qmpQueue.async { self.request(["execute": "cont"]); emit(["event": "state", "state": "running", "detail": ""]) }
    case "status": emit(["event": "state", "state": "running", "detail": "qemu \(arch)"])
    case "suspend": emit(["event": "state", "state": "running", "detail": "suspend to disk is not available with QEMU"])
    case "move", "drag": send(abs(u, v))
    case "down":
      buttons = command["button"] as? Int ?? 1
      let name = buttons == 2 ? "right" : "left"
      send(abs(u, v) + [["type": "btn", "data": ["down": true, "button": name]]])
    case "up":
      let name = buttons == 2 ? "right" : "left"
      send(abs(u, v) + [["type": "btn", "data": ["down": false, "button": name]]])
      buttons = 0
    case "scroll":
      let dy = command["dy"] as? Double ?? 0
      if dy != 0 {
        let name = dy > 0 ? "wheel-up" : "wheel-down"
        send([["type": "btn", "data": ["down": true, "button": name]], ["type": "btn", "data": ["down": false, "button": name]]])
      }
    case "key":
      guard let qcode = Self.qcodes[command["code"] as? Int ?? -1] else { return }
      let flags = command["flags"] as? Int ?? 0
      var mods: [String] = []
      if flags & (1 << 17) != 0 { mods.append("shift") }
      if flags & (1 << 18) != 0 { mods.append("ctrl") }
      if flags & (1 << 19) != 0 { mods.append("alt") }
      if flags & (1 << 20) != 0 { mods.append("meta_l") }
      func key(_ name: String, _ down: Bool) -> [String: Any] {
        ["type": "key", "data": ["down": down, "key": ["type": "qcode", "data": name]]]
      }
      // QEMU's HID keyboard queue holds 16 events; bursts drop key-ups (stuck keys). Pace them.
      let events = mods.map { key($0, true) } + [key(qcode, true), key(qcode, false)] + mods.reversed().map { key($0, false) }
      qmpQueue.async {
        for event in events {
          self.request(["execute": "input-send-event", "arguments": ["events": [event]]])
          usleep(12_000)
        }
      }
    default: break
    }
  }
}

extension SharedFrames {
  /// QEMU delivers RGB; store as opaque BGRA like the Virtualization backend.
  func writeRGB(_ data: Data, offset: Int, width w: Int, height h: Int) {
    guard SharedFrames.header + w * h * 4 <= SharedFrames.capacity else { return }
    begin()
    data.withUnsafeBytes { raw in
      let src = raw.baseAddress!.advanced(by: offset).assumingMemoryBound(to: UInt8.self)
      let dst = (pointer + SharedFrames.header).assumingMemoryBound(to: UInt8.self)
      for i in 0..<(w * h) {
        dst[i * 4] = src[i * 3 + 2]
        dst[i * 4 + 1] = src[i * 3 + 1]
        dst[i * 4 + 2] = src[i * 3]
        dst[i * 4 + 3] = 255
      }
    }
    end(w, h)
  }
}
