package com.orinel.unicraft.client

import com.google.gson.JsonParser
import org.slf4j.LoggerFactory
import java.io.BufferedWriter
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap

/**
 * Saved machine definition (vm.json). The helper reads the same file; Unicraft-only fields
 * are ignored there. Paths are absolute and chosen by the user.
 */
data class VmConfig(
    val name: String,
    val cpus: Int = 2,
    val memoryMB: Long = 4096,
    val disk: String? = null,
    val diskGb: Int = 0,
    val iso: String? = null,
    val kernel: String? = null,
    val initrd: String? = null,
    val cmdline: String? = null,
    val width: Int = 1280,
    val height: Int = 800,
    val fps: Int = 30,
    /** null/"vz": Apple Virtualization. "qemu-x86_64" (emulated) or "qemu-aarch64" (HVF). */
    val backend: String? = null,
    val keyboard: GuestLayout? = GuestLayout.US,
)

enum class VmBackend(val id: String?, val label: String) {
    VZ(null, "Apple Virtualization"),
    QEMU_ARM("qemu-aarch64", "QEMU ARM64 (HVF)"),
    QEMU_X86("qemu-x86_64", "QEMU x86_64 (emulated)");

    val available get() = id == null && System.getProperty("os.arch") in setOf("aarch64", "arm64", "x86_64", "amd64") ||
        id != null && listOf("/opt/homebrew/bin", "/usr/local/bin", "/opt/local/bin").any {
            java.nio.file.Files.isExecutable(java.nio.file.Path.of(it, "qemu-system-" + id.removePrefix("qemu-")))
        }

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id } ?: VZ
    }
}

/**
 * Real virtual machines through Apple's Virtualization.framework. Each machine runs in its
 * own UnicraftVM helper process (signed with the virtualization entitlement); its display is
 * shared as a framebuffer and its input arrives as JSON lines. Machines live in
 * ~/Library/Application Support/Unicraft/VMs/<name>/.
 */
object Vms {
    private val log = LoggerFactory.getLogger("unicraft")
    val root: Path = Path.of(System.getProperty("user.home"), "Library", "Application Support", "Unicraft", "VMs")

    class Running(val name: String, val process: Process, val input: BufferedWriter, layout: GuestLayout) {
        val keyboard = GuestKeyboard(layout) { enqueue(it) }
        private val commands = java.util.concurrent.ArrayBlockingQueue<String>(256)
        private val writer = Thread.ofVirtual().name("unicraft-input-$name").start {
            try {
                while (true) {
                    val line = commands.take()
                    if (line.isEmpty()) break
                    input.write(line)
                    input.newLine()
                    input.flush()
                }
            } catch (_: java.io.IOException) {
                // Pipe closure is normal during guest shutdown.
            } finally { runCatching { input.close() } }
        }

        fun enqueue(line: String): Boolean {
            if (!process.isAlive || !writer.isAlive) return false
            if (commands.offer(line)) return true
            // Never block Minecraft on an unresponsive guest. End input and clear held keys.
            commands.clear()
            commands.offer("""{"op":"reset"}""")
            return false
        }

        fun closeInput() {
            commands.clear()
            commands.offer("""{"op":"reset"}""")
            commands.offer("")
        }
        @Volatile var state = "starting"
        @Volatile var detail = ""
        @Volatile var frames: String? = null
        @Volatile var window = 0
        val pid get() = process.pid().toInt()
    }

    val running = ConcurrentHashMap<String, Running>()
    /** Last reported state of machines that have exited (error details survive the process). */
    val last = ConcurrentHashMap<String, String>()

    fun valid(name: String) = name.matches(Regex("[A-Za-z0-9 ._-]{1,40}")) && !name.startsWith(".")
    fun dir(name: String): Path = root.resolve(name)

    fun list(): List<VmConfig> = runCatching {
        Files.list(root).use { s -> s.toList() }.mapNotNull { d -> load(d.fileName.toString()) }.sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())

    fun load(name: String): VmConfig? = runCatching {
        Desktop.json.fromJson(Files.readString(dir(name).resolve("vm.json")), VmConfig::class.java)?.let { it.copy(name = name, keyboard = it.keyboard ?: GuestLayout.US) }
    }.getOrNull()

    fun save(config: VmConfig) {
        val d = dir(config.name)
        Files.createDirectories(d)
        val tmp = Files.createTempFile(d, "vm-", ".tmp")
        Files.writeString(tmp, Desktop.json.toJson(config))
        Files.move(tmp, d.resolve("vm.json"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    /** Creates the machine and a sparse disk. Callers confirm the size with the user first. */
    fun create(name: String, cpus: Int, memoryGb: Int, diskGb: Int, iso: String?, backend: VmBackend = VmBackend.VZ): String? {
        if (!valid(name)) return "Use letters, digits, spaces, dot, dash or underscore"
        if (Files.exists(dir(name))) return "A machine with that name exists"
        val free = Files.getFileStore(root.parent.parent).usableSpace / (1L shl 30)
        if (diskGb > free) return "Only $free GB free; choose a smaller disk"
        return runCatching {
            Files.createDirectories(dir(name))
            val disk = dir(name).resolve("disk.img")
            // Sparse: blocks are only allocated when the guest writes them.
            RandomAccessFile(disk.toFile(), "rw").use { it.setLength(diskGb.toLong() shl 30) }
            val s = Settings.current
            save(VmConfig(name, cpus.coerceIn(1, s.vmCpus), memoryGb.coerceIn(1, s.vmMemoryGb) * 1024L,
                disk.toString(), diskGb, iso, backend = backend.id))
            null
        }.getOrElse { log.warn("VM creation failed", it); "Could not create the machine: ${it.message}" }
    }

    /** Removes the machine and its disk. Callers confirm with the user first. */
    fun delete(name: String): Boolean {
        if (running.containsKey(name) || !valid(name)) return false
        return runCatching {
            Files.walk(dir(name)).use { s -> s.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
            true
        }.getOrDefault(false)
    }

    /** Extracts the signed helper once per build; its embedded signature carries the entitlement. */
    private fun helper(): Path? = runCatching {
        val bytes = javaClass.getResourceAsStream("/native/macos/UnicraftVM")?.use { it.readAllBytes() } ?: return null
        val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).take(16)
        val file = root.parent.resolve("helper").resolve(hash).resolve("UnicraftVM")
        if (!Files.isRegularFile(file) || Files.size(file) != bytes.size.toLong()) {
            Files.createDirectories(file.parent)
            val tmp = Files.createTempFile(file.parent, "helper-", ".tmp")
            Files.write(tmp, bytes)
            tmp.toFile().setExecutable(true, true)
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
        file
    }.onFailure { log.warn("Could not prepare the VM helper", it) }.getOrNull()

    fun start(name: String): String? {
        if (running.containsKey(name)) return null
        val config = load(name) ?: return "Machine not found"
        // QEMU can boot into its firmware shell without media; Virtualization needs something to boot.
        if (config.backend == null && config.disk == null && config.iso == null && config.kernel == null)
            return "Choose installation media first"
        if (config.iso != null && !Files.isRegularFile(Path.of(config.iso)))
            return "Installation media not found (${config.iso.substringAfterLast('/')}). Reconnect the drive or eject it."
        if (!VmBackend.of(config.backend).available) return "${VmBackend.of(config.backend).label} is not available on this Mac"
        val exe = helper() ?: return "VM helper unavailable"
        val s = Settings.current
        if (config.cpus > s.vmCpus || config.memoryMB > s.vmMemoryGb * 1024L)
            return "Exceeds the VM limits in Settings (${s.vmCpus} cores, ${s.vmMemoryGb} GB)"
        return runCatching {
            val process = ProcessBuilder(exe.toString(), dir(name).toString())
                .redirectError(dir(name).resolve("helper.log").toFile())
                .start()
            val run = Running(name, process, process.outputWriter(), config.keyboard ?: GuestLayout.US)
            running[name] = run
            last.remove(name)
            Thread.ofVirtual().name("unicraft-vm-$name").start { read(run) }
            log.info("Started VM {} (pid {})", name, process.pid())
            null
        }.getOrElse { "Could not start: ${it.message}" }
    }

    private fun read(run: Running) {
        runCatching {
            run.process.inputReader().forEachLine { line ->
                val json = runCatching { JsonParser.parseString(line).asJsonObject }.getOrNull() ?: return@forEachLine
                when (json.get("event")?.asString) {
                    "window" -> {
                        run.window = json.get("id")?.asInt ?: 0
                        run.frames = json.get("frames")?.asString
                    }
                    "state" -> {
                        run.state = json.get("state")?.asString ?: run.state
                        run.detail = json.get("detail")?.asString ?: ""
                        log.info("VM {}: {} {}", run.name, run.state, run.detail)
                    }
                }
            }
        }
    }

    private fun command(name: String, json: String): Boolean {
        val run = running[name] ?: return false
        return run.enqueue(json)
    }

    fun stop(name: String) = command(name, """{"op":"stop"}""")
    fun kill(name: String) = command(name, """{"op":"kill"}""")
    fun pause(name: String) = command(name, """{"op":"pause"}""")
    fun resume(name: String) = command(name, """{"op":"resume"}""")
    fun suspend(name: String) = command(name, """{"op":"suspend"}""")

    fun frames(name: String) = running[name]?.frames?.takeIf { Files.exists(Path.of(it)) }

    fun tick() {
        for ((name, run) in running) {
            if (run.process.isAlive) continue
            running.remove(name)
            run.closeInput()
            val code = run.process.exitValue()
            val reason = when {
                run.state == "suspended" -> "suspended"
                code == 0 -> "stopped"
                else -> "failed (exit $code) ${run.detail}".trim()
            }
            last[name] = reason
            log.info("VM {} exited: {}", name, reason)
            reapQemu(name)
            Desktop.all.filter { it.source?.vm == name }.forEach { it.detach() }
        }
        restarts.toList().forEach { name ->
            if (!running.containsKey(name)) { restarts.remove(name); start(name) }
        }
    }

    /** If the helper died abruptly, its QEMU child would outlive it: stop that process too. */
    private fun reapQemu(name: String) {
        val file = dir(name).resolve("qemu.pid")
        val pid = runCatching { Files.readString(file).trim().toLong() }.getOrNull() ?: return
        ProcessHandle.of(pid).filter { h -> h.info().command().orElse("").contains("qemu-system") }.ifPresent {
            log.info("Stopping orphaned QEMU {} of {}", pid, name)
            it.destroy()
        }
        runCatching { Files.deleteIfExists(file) }
    }

    private val restarts = mutableSetOf<String>()
    fun restart(name: String) {
        if (!running.containsKey(name)) { start(name); return }
        restarts += name
        if (!stop(name)) kill(name)
    }

    fun state(name: String) = running[name]?.state ?: last[name] ?: "off"

    /** Unicraft exits: guests get an ACPI shutdown request (the helper forces it after 20 s). */
    fun shutdown() {
        running.values.forEach { it.closeInput() }
    }

    /** Running VM displays become sources; helper windows never appear as plain windows. */
    fun resolve(rows: List<Source>): List<Source> {
        val helpers = running.values.map { it.pid }.toSet()
        val vms = running.values.filter { it.frames != null && it.state != "stopped" }.map {
            Source(kind = 2, id = it.name.hashCode(), pid = it.pid, app = "Virtual machine", title = it.name,
                width = load(it.name)?.width ?: 1280, height = load(it.name)?.height ?: 800, vm = it.name)
        }
        return rows.filter { it.pid !in helpers } + vms
    }

    fun keyboard(panel: Panel) = panel.source?.vm?.let { running[it]?.keyboard }

    fun input(panel: Panel, kind: Int, u: Double, v: Double, key: Int): Int {
        val name = panel.source?.vm ?: return -1
        if (!running.containsKey(name)) return -1
        val ok = when (kind) {
            PanelInput.BEGIN -> true
            PanelInput.END -> running[name]?.keyboard?.reset() ?: false
            PanelInput.LEFT, PanelInput.RIGHT ->
                command(name, """{"op":"down","u":$u,"v":$v,"button":$kind,"clicks":${if (key == 2) 2 else 1}}""")
            PanelInput.DRAG -> command(name, """{"op":"drag","u":$u,"v":$v}""")
            PanelInput.UP -> command(name, """{"op":"up","u":$u,"v":$v}""")
            PanelInput.MOVE -> command(name, """{"op":"move","u":$u,"v":$v}""")
            PanelInput.SCROLL -> {
                val dx = (key shr 16).toShort() / 100.0
                val dy = key.toShort() / 100.0
                command(name, """{"op":"scroll","u":$u,"v":$v,"dx":$dx,"dy":$dy}""")
            }
            PanelInput.KEY -> command(name, """{"op":"key","code":53,"flags":0}""")
            else -> false
        }
        return if (ok) 1 else -1
    }
}
