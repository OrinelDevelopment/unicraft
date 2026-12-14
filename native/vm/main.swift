import AppKit
import Darwin
import Foundation
import Virtualization
import CoreImage
import IOSurface
import Accelerate

// UnicraftVM: one virtual machine per process, driven by JSON lines on stdin and reporting
// JSON lines on stdout. Runs outside the JVM so it can carry the virtualization entitlement.
// Usage: UnicraftVM <machine directory>   (expects vm.json in that directory)

struct Config: Codable {
  var name: String
  var cpus: Int
  var memoryMB: UInt64
  var disk: String?
  var iso: String?
  var kernel: String?
  var initrd: String?
  var cmdline: String?
  var width: Int?
  var height: Int?
  var fps: Int?
  var backend: String?
}

/// Shared framebuffer: a 64-byte header (magic, seq, width, height, stride) followed by BGRA
/// rows. `seq` is odd while a frame is being written (seqlock), so readers never see tears.
final class SharedFrames {
  static let magic: UInt32 = 0x46_4D_56_55  // "UVMF"
  static let header = 64
  static let capacity = header + 7680 * 4320 * 4
  let pointer: UnsafeMutableRawPointer
  private var seq: UInt32 = 0

  init?(_ url: URL) {
    let fd = open(url.path, O_RDWR | O_CREAT | O_TRUNC, 0o600)
    guard fd >= 0, ftruncate(fd, off_t(Self.capacity)) == 0 else { return nil }
    let map = mmap(nil, Self.capacity, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0)
    close(fd)
    guard let map, map != MAP_FAILED else { return nil }
    pointer = map
    pointer.storeBytes(of: Self.magic, as: UInt32.self)
  }

  func begin() {
    seq &+= 1
    pointer.storeBytes(of: seq, toByteOffset: 4, as: UInt32.self)  // odd: writing
    OSMemoryBarrier()
  }

  func end(_ w: Int, _ h: Int) {
    pointer.storeBytes(of: UInt32(w), toByteOffset: 8, as: UInt32.self)
    pointer.storeBytes(of: UInt32(h), toByteOffset: 12, as: UInt32.self)
    pointer.storeBytes(of: UInt32(w * 4), toByteOffset: 16, as: UInt32.self)
    OSMemoryBarrier()
    seq &+= 1
    pointer.storeBytes(of: seq, toByteOffset: 4, as: UInt32.self)  // even: complete
  }

  func write(_ surface: IOSurface) {
    let w = surface.width
    let h = surface.height
    guard w > 0, h > 0, Self.header + w * h * 4 <= Self.capacity else { return }
    surface.lock(options: .readOnly, seed: nil)
    defer { surface.unlock(options: .readOnly, seed: nil) }
    begin()
    var src = vImage_Buffer(data: surface.baseAddress, height: UInt(h), width: UInt(w), rowBytes: surface.bytesPerRow)
    var dst = vImage_Buffer(data: pointer + Self.header, height: UInt(h), width: UInt(w), rowBytes: w * 4)
    vImageCopyBuffer(&src, &dst, 4, vImage_Flags(kvImageNoFlags))
    // Guest framebuffers are XRGB: force opaque alpha (BGRA byte 3).
    vImageOverwriteChannelsWithScalar_ARGB8888(255, &dst, &dst, 0x1, vImage_Flags(kvImageNoFlags))
    end(w, h)
  }
}

func emit(_ object: [String: Any]) {
  guard let data = try? JSONSerialization.data(withJSONObject: object)
  else { return }
  // An exited client closes stdout. Never throw an Objective-C exception on EPIPE.
  try? FileHandle.standardOutput.write(contentsOf: data + Data([10]))
}

func fail(_ message: String) -> Never {
  emit(["event": "state", "state": "error", "detail": message])
  exit(2)
}

signal(SIGPIPE, SIG_IGN)
let directory = URL(fileURLWithPath: CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : ".")
func loadConfig() -> Config {
  guard let raw = try? Data(contentsOf: directory.appendingPathComponent("vm.json")),
    let parsed = try? JSONDecoder().decode(Config.self, from: raw)
  else { fail("vm.json missing or invalid") }
  return parsed
}
let config = loadConfig()

func file(_ name: String) -> URL { directory.appendingPathComponent(name) }

func machineConfiguration() throws -> VZVirtualMachineConfiguration {
  let c = VZVirtualMachineConfiguration()
  let cores = max(VZVirtualMachineConfiguration.minimumAllowedCPUCount,
    min(config.cpus, VZVirtualMachineConfiguration.maximumAllowedCPUCount))
  c.cpuCount = cores
  let memory = config.memoryMB * 1024 * 1024
  c.memorySize = max(VZVirtualMachineConfiguration.minimumAllowedMemorySize,
    min(memory, VZVirtualMachineConfiguration.maximumAllowedMemorySize))

  // Stable machine identity across restarts (required for EFI variable continuity).
  let platform = VZGenericPlatformConfiguration()
  let idFile = file("machine-id.bin")
  if let data = try? Data(contentsOf: idFile), let id = VZGenericMachineIdentifier(dataRepresentation: data) {
    platform.machineIdentifier = id
  } else {
    try platform.machineIdentifier.dataRepresentation.write(to: idFile)
  }
  c.platform = platform

  if let kernel = config.kernel {
    let loader = VZLinuxBootLoader(kernelURL: URL(fileURLWithPath: kernel))
    if let initrd = config.initrd { loader.initialRamdiskURL = URL(fileURLWithPath: initrd) }
    loader.commandLine = config.cmdline ?? "console=hvc0"
    c.bootLoader = loader
  } else {
    let loader = VZEFIBootLoader()
    let store = file("nvram.bin")
    loader.variableStore = FileManager.default.fileExists(atPath: store.path)
      ? VZEFIVariableStore(url: store)
      : try VZEFIVariableStore(creatingVariableStoreAt: store)
    c.bootLoader = loader
  }

  var storage: [VZStorageDeviceConfiguration] = []
  if let disk = config.disk {
    let attachment = try VZDiskImageStorageDeviceAttachment(url: URL(fileURLWithPath: disk), readOnly: false)
    storage.append(VZVirtioBlockDeviceConfiguration(attachment: attachment))
  }
  if let iso = config.iso {
    // Installation media is always attached read-only.
    let attachment = try VZDiskImageStorageDeviceAttachment(url: URL(fileURLWithPath: iso), readOnly: true)
    storage.append(VZUSBMassStorageDeviceConfiguration(attachment: attachment))
  }
  c.storageDevices = storage

  let network = VZVirtioNetworkDeviceConfiguration()
  network.attachment = VZNATNetworkDeviceAttachment()
  let macFile = file("mac.txt")
  if let text = try? String(contentsOf: macFile, encoding: .utf8),
    let mac = VZMACAddress(string: text.trimmingCharacters(in: .whitespacesAndNewlines)) {
    network.macAddress = mac
  } else {
    try network.macAddress.string.write(to: macFile, atomically: true, encoding: .utf8)
  }
  c.networkDevices = [network]

  let graphics = VZVirtioGraphicsDeviceConfiguration()
  graphics.scanouts = [VZVirtioGraphicsScanoutConfiguration(
    widthInPixels: config.width ?? 1280, heightInPixels: config.height ?? 800)]
  c.graphicsDevices = [graphics]
  c.keyboards = [VZUSBKeyboardConfiguration()]
  c.pointingDevices = [VZUSBScreenCoordinatePointingDeviceConfiguration()]
  c.entropyDevices = [VZVirtioEntropyDeviceConfiguration()]
  c.memoryBalloonDevices = [VZVirtioTraditionalMemoryBalloonDeviceConfiguration()]

  // Guest console output goes to a log for boot diagnostics.
  FileManager.default.createFile(atPath: file("console.log").path, contents: nil)
  if let log = try? FileHandle(forWritingTo: file("console.log")) {
    let serial = VZVirtioConsoleDeviceSerialPortConfiguration()
    serial.attachment = VZFileHandleSerialPortAttachment(fileHandleForReading: nil, fileHandleForWriting: log)
    c.serialPorts = [serial]
  }
  try c.validate()
  return c
}

final class Host: NSObject, VZVirtualMachineDelegate, NSWindowDelegate {
  var machine: VZVirtualMachine!
  var configuration: VZVirtualMachineConfiguration!
  let view = VZVirtualMachineView()
  var window: NSWindow!
  var activity: NSObjectProtocol?
  var buttons = 0
  private var pressed: [UInt16] = []
  private var flags: UInt = 0
  private let modifierMasks: [UInt16: UInt] = [
    56: (1 << 17) | 2, 60: (1 << 17) | 4, 59: (1 << 18) | 1, 62: (1 << 18) | 0x2000,
    58: (1 << 19) | 0x20, 61: (1 << 19) | 0x40, 55: (1 << 20) | 8, 54: (1 << 20) | 16
  ]

  private func edge(_ code: UInt16, _ down: Bool) {
    if down {
      if pressed.contains(code) { return }
      pressed.append(code)
    } else { pressed.removeAll { $0 == code } }
    if modifierMasks[code] != nil {
      flags = pressed.reduce(0) { $0 | (modifierMasks[$1] ?? 0) }
      modifier(code, flags)
    } else { key(code, down, flags, "") }
  }
  var shared: SharedFrames?
  var lastSeed: UInt32 = .max
  var timer: Timer?

  /// The VM view presents the guest scanout as an IOSurface layer. Export it on change.
  func exportFrame() {
    func find(_ layer: CALayer) -> IOSurface? {
      if let c = layer.contents, CFGetTypeID(c as CFTypeRef) == IOSurfaceGetTypeID() { return (c as! IOSurface) }
      for sub in layer.sublayers ?? [] { if let found = find(sub) { return found } }
      return nil
    }
    guard let root = view.layer, let surface = find(root) else { return }
    let seed = surface.seed
    if seed == lastSeed { return }
    lastSeed = seed
    shared?.write(surface)
  }

  func launch() {
    do { configuration = try machineConfiguration() } catch { fail("configuration: \(error.localizedDescription)") }
    machine = VZVirtualMachine(configuration: configuration)
    machine.delegate = self
    view.virtualMachine = machine
    view.capturesSystemKeys = true
    if #available(macOS 14, *) { view.automaticallyReconfiguresDisplay = false }
    // One guest pixel per captured pixel: the window's backing store matches the scanout.
    let scale = NSScreen.main?.backingScaleFactor ?? 2
    let size = NSSize(width: CGFloat(config.width ?? 1280) / scale, height: CGFloat(config.height ?? 800) / scale)
    window = NSWindow(contentRect: NSRect(origin: NSPoint(x: 24, y: 24), size: size),
      styleMask: [.titled, .miniaturizable], backing: .buffered, defer: false)
    window.title = "Unicraft VM – \(config.name)"
    window.contentView = view
    window.delegate = self
    window.isReleasedWhenClosed = false
    // Present on every Space (including fullscreen ones) so the view keeps rendering and can be
    // captured, but stay behind all normal windows: the guest is meant to be seen in Minecraft.
    window.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary, .stationary, .ignoresCycle]
    window.orderBack(nil)
    window.makeFirstResponder(view)
    // Keep rendering while occluded behind Minecraft.
    activity = ProcessInfo.processInfo.beginActivity(
      options: [.userInitiated, .idleSystemSleepDisabled], reason: "Unicraft virtual machine display")
    shared = SharedFrames(file("display.frames"))
    let fps = Double(max(1, min(config.fps ?? 30, 60)))
    timer = Timer.scheduledTimer(withTimeInterval: 1 / fps, repeats: true) { _ in self.exportFrame() }
    emit(["event": "window", "id": window.windowNumber, "pid": getpid(), "frames": file("display.frames").path])
    start()
  }

  func state() -> String {
    switch machine.state {
    case .running: return "running"
    case .paused: return "paused"
    case .starting: return "starting"
    case .stopping: return "stopping"
    case .pausing: return "pausing"
    case .resuming: return "resuming"
    case .error: return "error"
    default: return "stopped"
    }
  }

  func report(_ detail: String = "") { emit(["event": "state", "state": state(), "detail": detail]) }

  func start() {
    #if arch(arm64)
    let saved = file("suspended.vzvmsave")
    if #available(macOS 14, *), FileManager.default.fileExists(atPath: saved.path) {
      machine.restoreMachineStateFrom(url: saved) { error in
        try? FileManager.default.removeItem(at: saved)
        if let error {
          self.report("restore failed, booting fresh: \(error.localizedDescription)")
          self.machine = VZVirtualMachine(configuration: self.configuration)  // fresh instance
          self.machine.delegate = self
          self.view.virtualMachine = self.machine
          self.boot()
          return
        }
        self.machine.resume { _ in self.report("restored") }
      }
      return
    }
    #endif
    boot()
  }

  func boot() {
    machine.start { result in
      if case .failure(let error) = result {
        self.report("start failed: \(error.localizedDescription)")
        exit(4)
      } else { self.report() }
    }
  }

  /// Save the running guest to disk and quit (resumed by the next start).
  func suspend() {
    #if arch(arm64)
    guard #available(macOS 14, *) else { report("suspend needs macOS 14"); return }
    do { try configuration.validateSaveRestoreSupport() } catch {
      report("suspend unsupported: \(error.localizedDescription)"); return
    }
    machine.pause { _ in
      self.machine.saveMachineStateTo(url: file("suspended.vzvmsave")) { error in
        if let error { self.report("suspend failed: \(error.localizedDescription)"); self.machine.resume { _ in }; return }
        emit(["event": "state", "state": "suspended", "detail": ""])
        exit(0)
      }
    }
    #else
    report("suspend to disk needs Apple silicon")
    #endif
  }

  func guestDidStop(_ virtualMachine: VZVirtualMachine) {
    report("guest shut down")
    exit(0)
  }

  func virtualMachine(_ virtualMachine: VZVirtualMachine, didStopWithError error: Error) {
    report("stopped with error: \(error.localizedDescription)")
    exit(3)
  }

  /// Synthesized events go straight to the VM view; the host app is never activated.
  func mouse(_ type: NSEvent.EventType, _ u: Double, _ v: Double, clicks: Int = 1) {
    let bounds = view.bounds
    let point = view.convert(NSPoint(x: u * bounds.width, y: (1 - v) * bounds.height), to: nil)
    guard let event = NSEvent.mouseEvent(with: type, location: point, modifierFlags: [],
      timestamp: ProcessInfo.processInfo.systemUptime, windowNumber: window.windowNumber, context: nil,
      eventNumber: 0, clickCount: clicks, pressure: type == .leftMouseUp || type == .rightMouseUp ? 0 : 1)
    else { return }
    switch type {
    case .leftMouseDown: view.mouseDown(with: event)
    case .leftMouseUp: view.mouseUp(with: event)
    case .rightMouseDown: view.rightMouseDown(with: event)
    case .rightMouseUp: view.rightMouseUp(with: event)
    case .leftMouseDragged: view.mouseDragged(with: event)
    case .rightMouseDragged: view.rightMouseDragged(with: event)
    default: view.mouseMoved(with: event)
    }
  }

  func scroll(_ u: Double, _ v: Double, _ dx: Double, _ dy: Double) {
    mouse(.mouseMoved, u, v)
    guard let cg = CGEvent(scrollWheelEvent2Source: nil, units: .line, wheelCount: 2,
      wheel1: Int32(dy.rounded()), wheel2: Int32(dx.rounded()), wheel3: 0),
      let event = NSEvent(cgEvent: cg) else { return }
    view.scrollWheel(with: event)
  }

  func key(_ code: UInt16, _ down: Bool, _ flags: UInt, _ text: String) {
    let modifiers = NSEvent.ModifierFlags(rawValue: flags)
    guard let event = NSEvent.keyEvent(with: down ? .keyDown : .keyUp, location: .zero, modifierFlags: modifiers,
      timestamp: ProcessInfo.processInfo.systemUptime, windowNumber: window.windowNumber, context: nil,
      characters: text, charactersIgnoringModifiers: text, isARepeat: false, keyCode: code)
    else { return }
    if down { view.keyDown(with: event) } else { view.keyUp(with: event) }
  }

  /// Diagnostics: describe the view's layer tree and save IOSurface-backed contents as PNG.
  func snapshot() {
    var lines: [String] = []
    var saved = 0
    func walk(_ layer: CALayer, _ depth: Int) {
      let contents = layer.contents.map { String(describing: type(of: $0 as AnyObject)) } ?? "nil"
      lines.append(String(repeating: " ", count: depth) + "\(type(of: layer)) \(layer.bounds.size) contents=\(contents)")
      if let c = layer.contents, CFGetTypeID(c as CFTypeRef) == IOSurfaceGetTypeID() {
        let surface = c as! IOSurface
        let image = CIImage(ioSurface: surface)
        if let cg = CIContext().createCGImage(image, from: image.extent),
          let dest = CGImageDestinationCreateWithURL(file("snapshot-\(saved).png") as CFURL, "public.png" as CFString, 1, nil) {
          CGImageDestinationAddImage(dest, cg, nil)
          CGImageDestinationFinalize(dest)
          lines.append(String(repeating: " ", count: depth) + "  saved snapshot-\(saved).png \(surface.width)x\(surface.height)")
          saved += 1
        }
      }
      for sub in layer.sublayers ?? [] { walk(sub, depth + 1) }
    }
    if let root = view.layer { walk(root, 0) }
    emit(["event": "snapshot", "layers": lines.joined(separator: "\n"), "saved": saved])
  }

  func modifier(_ code: UInt16, _ flags: UInt) {
    guard let event = NSEvent.keyEvent(with: .flagsChanged, location: .zero,
      modifierFlags: NSEvent.ModifierFlags(rawValue: flags), timestamp: ProcessInfo.processInfo.systemUptime,
      windowNumber: window.windowNumber, context: nil, characters: "", charactersIgnoringModifiers: "",
      isARepeat: false, keyCode: code)
    else { return }
    view.flagsChanged(with: event)
  }

  func handle(_ line: String) {
    guard let data = line.data(using: .utf8),
      let command = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
      let op = command["op"] as? String
    else { return }
    let u = command["u"] as? Double ?? 0
    let v = command["v"] as? Double ?? 0
    switch op {
    case "stop":
      // Ask the guest to shut down (ACPI power button); "kill" forces.
      do { try machine.requestStop() } catch { report("stop request failed: \(error.localizedDescription)") }
    case "kill":
      machine.stop { _ in self.report("forced stop"); exit(0) }
    case "suspend":
      suspend()
    case "pause":
      machine.pause { _ in self.report() }
    case "resume":
      machine.resume { _ in self.report() }
    case "status":
      report()
    case "snapshot":
      snapshot()
    case "down":
      mouse(command["button"] as? Int == 2 ? .rightMouseDown : .leftMouseDown, u, v, clicks: command["clicks"] as? Int ?? 1)
      buttons = command["button"] as? Int ?? 1
    case "drag":
      mouse(buttons == 2 ? .rightMouseDragged : .leftMouseDragged, u, v)
    case "up":
      mouse(buttons == 2 ? .rightMouseUp : .leftMouseUp, u, v)
      buttons = 0
    case "move":
      mouse(.mouseMoved, u, v)
    case "scroll":
      scroll(u, v, command["dx"] as? Double ?? 0, command["dy"] as? Double ?? 0)
    case "edge":
      guard let value = command["code"] as? Int, let code = UInt16(exactly:value),
            let down = command["down"] as? Bool else { return }
      edge(code,down)
    case "reset":
      for code in pressed.reversed() { edge(code,false) }
      if buttons != 0 {
        mouse(buttons == 2 ? .rightMouseUp : .leftMouseUp, u, v)
        buttons = 0
      }
    case "key":
      let code = UInt16(command["code"] as? Int ?? 0)
      let flags = UInt(command["flags"] as? Int ?? 0)
      let text = command["text"] as? String ?? ""
      // The VM view keeps modifier state from flagsChanged events, not from key event flags.
      let mods: [(UInt, UInt16)] = [(1 << 17, 56), (1 << 18, 59), (1 << 19, 58), (1 << 20, 55)]
      // Real events also carry device-dependent left-key bits (NX_DEVICEL*KEYMASK); the VM view uses them.
      let device: [UInt: UInt] = [1 << 17: 0x2, 1 << 18: 0x1, 1 << 19: 0x20, 1 << 20: 0x8]
      var held: UInt = 0
      for (mask, keyCode) in mods where flags & mask != 0 {
        held |= mask | device[mask]!
        modifier(keyCode, held)
      }
      key(code, true, held, text)
      key(code, false, held, text)
      for (mask, keyCode) in mods.reversed() where flags & mask != 0 {
        held &= ~(mask | device[mask]!)
        modifier(keyCode, held)
      }
    default:
      break
    }
  }
}

// A closed QMP socket or stdout pipe must surface as an error, not kill the helper
// before it can report a clean guest shutdown.
let app = NSApplication.shared
app.setActivationPolicy(.accessory)
let host = Host()
var qemu: QemuHost?
if let backend = config.backend, backend.hasPrefix("qemu-") {
  qemu = QemuHost(arch: String(backend.dropFirst(5)))
  qemu!.launch()
} else {
  host.launch()
}

func dispatch(_ line: String) {
  if let q = qemu {
    guard let data = line.data(using: .utf8),
      let command = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
      let op = command["op"] as? String else { return }
    q.handle(command, op)
  } else {
    host.handle(line)
  }
}
// Commands arrive on stdin; EOF means Unicraft went away, so stop the guest.
DispatchQueue.global(qos: .userInitiated).async {
  // Pipe reads can split JSON, including UTF-8 characters and modifier releases.
  while let line = readLine() {
    DispatchQueue.main.async { dispatch(line) }
  }
  DispatchQueue.main.async {
    dispatch("{\"op\":\"reset\"}")
    dispatch("{\"op\":\"stop\"}")
    DispatchQueue.main.asyncAfter(deadline: .now() + 20) { dispatch("{\"op\":\"kill\"}") }
  }
}
app.run()
