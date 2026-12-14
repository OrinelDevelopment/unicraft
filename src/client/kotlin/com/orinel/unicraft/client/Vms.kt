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

    class Running(val name: String, val process: Process, val input: BufferedWriter) {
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
        Desktop.json.fromJson(Files.readString(dir(name).resolve("vm.json")), VmConfig::class.java)?.copy(name = name)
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
            val run = Running(name, process, process.outputWriter())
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
        return runCatching { run.input.write(json); run.input.newLine(); run.input.flush(); true }.getOrDefault(false)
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
        running.values.forEach { runCatching { it.input.close() } }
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

    // --- Input: Unicraft pointer and keys → helper commands (US keyboard layout for text). ---

    private val codes = mapOf(
        4 to 0, 5 to 11, 6 to 8, 7 to 2, 8 to 14, 9 to 3, 10 to 5, 11 to 4, 12 to 34, 13 to 38, 14 to 40, 15 to 37,
        16 to 46, 17 to 45, 18 to 31, 19 to 35, 20 to 12, 21 to 15, 22 to 1, 23 to 17, 24 to 32, 25 to 9, 26 to 13,
        27 to 7, 28 to 16, 29 to 6, 30 to 18, 31 to 19, 32 to 20, 33 to 21, 34 to 23, 35 to 22, 36 to 26, 37 to 28,
        38 to 25, 39 to 29, 40 to 36, 41 to 53, 42 to 51, 43 to 48, 44 to 49, 45 to 27, 46 to 24, 47 to 33, 48 to 30,
        49 to 42, 51 to 41, 52 to 39, 53 to 50, 54 to 43, 55 to 47, 56 to 44,
        58 to 122, 59 to 120, 60 to 99, 61 to 118, 62 to 96, 63 to 97, 64 to 98, 65 to 100, 66 to 101, 67 to 109,
        68 to 103, 69 to 111, 74 to 115, 75 to 116, 76 to 117, 77 to 119, 78 to 121, 79 to 124, 80 to 123, 81 to 125, 82 to 126,
    )
    private const val SHIFT = 1 shl 17
    private const val CONTROL = 1 shl 18
    private const val OPTION = 1 shl 19
    private const val COMMAND = 1 shl 20
    /** Index = macOS virtual keycode on a US layout (gaps are non-character keys). */
    private val plain = "asdfhgzxcv bqweryt123465=97-80]ou[ip lj'k;\\,/nm.  `"
    private val shifted = mapOf('!' to '1', '@' to '2', '#' to '3', '$' to '4', '%' to '5', '^' to '6', '&' to '7',
        '*' to '8', '(' to '9', ')' to '0', '_' to '-', '+' to '=', '{' to '[', '}' to ']', '|' to '\\', ':' to ';',
        '"' to '\'', '<' to ',', '>' to '.', '?' to '/', '~' to '`')

    /** US layout: character → (virtual keycode, needs Shift). */
    private fun keyFor(c: Char): Pair<Int, Boolean>? {
        if (c == ' ') return 49 to false
        val lower = c.lowercaseChar()
        val base = shifted[c] ?: lower
        val index = plain.indexOf(base)
        if (index < 0 || base == ' ') return null
        return index to (c != lower || shifted.containsKey(c))
    }

    private fun quote(text: String) = com.google.gson.JsonPrimitive(text).toString()

    fun input(panel: Panel, kind: Int, u: Double, v: Double, key: Int): Int {
        val name = panel.source?.vm ?: return -1
        if (!running.containsKey(name)) return -1
        val ok = when (kind) {
            PanelInput.BEGIN, PanelInput.END -> true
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
            PanelInput.TEXT -> {
                val c = key.toChar()
                val (code, shift) = keyFor(c) ?: return 0
                command(name, """{"op":"key","code":$code,"flags":${if (shift) SHIFT else 0},"text":${quote(c.toString())}}""")
            }
            PanelInput.KEY -> {
                val code = codes[key and 0xffff] ?: return 0
                val mods = key shr 16
                var flags = 0
                if (mods and 3 != 0) flags = flags or SHIFT
                if (mods and 192 != 0) flags = flags or CONTROL
                if (mods and 768 != 0) flags = flags or OPTION
                if (mods and 3072 != 0) flags = flags or COMMAND
                command(name, """{"op":"key","code":$code,"flags":$flags}""")
            }
            else -> false
        }
        return if (ok) 1 else -1
    }
}
