package com.orinel.unicraft.client

import org.slf4j.LoggerFactory
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

enum class IsoArch(val label: String) {
    ARM64("ARM64"), X86_64("x86_64"), X86("x86 32-bit"), UNKNOWN("unknown");

    /** Backends that can boot this architecture on this Mac, best first. */
    val backends: List<VmBackend> get() {
        val armHost = System.getProperty("os.arch") in setOf("aarch64", "arm64")
        val list = when (this) {
            ARM64 -> if (armHost) listOf(VmBackend.VZ, VmBackend.QEMU_ARM) else listOf(VmBackend.QEMU_ARM)
            X86_64, X86 -> if (armHost) listOf(VmBackend.QEMU_X86) else listOf(VmBackend.VZ, VmBackend.QEMU_X86)
            UNKNOWN -> VmBackend.entries
        }
        return list.filter { it.available }
    }
}

/**
 * Remembers where installation ISOs are, the way desktop hypervisors do: files stay where
 * they are and are never copied or moved. Sources are ISOs you used or added, folders you
 * added, and mounted volumes (for example a Ventoy stick). Unplugged media show as missing.
 */
object IsoLibrary {
    private val log = LoggerFactory.getLogger("unicraft")
    private val file: Path = Vms.root.parent.resolve("iso-library.json")

    data class Saved(val files: MutableList<String> = mutableListOf(), val folders: MutableList<String> = mutableListOf())
    data class Entry(val path: String, val size: Long, val arch: IsoArch, val present: Boolean, val origin: String) {
        val name get() = path.substringAfterLast('/')
    }

    private var saved = Saved()
    @Volatile var entries: List<Entry> = emptyList()
        private set
    @Volatile var scanning = false
        private set
    private val archCache = ConcurrentHashMap<String, IsoArch>()

    fun load() {
        saved = runCatching { Desktop.json.fromJson(Files.readString(file), Saved::class.java) }.getOrNull() ?: Saved()
    }

    private fun save() {
        runCatching {
            Files.createDirectories(file.parent)
            val tmp = Files.createTempFile(file.parent, "isos-", ".tmp")
            Files.writeString(tmp, Desktop.json.toJson(saved))
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }.onFailure { log.warn("Could not save the ISO library", it) }
    }

    /** Remember an ISO by path (when it is added or used). */
    @Synchronized fun remember(path: String) {
        if (path !in saved.files) { saved.files.add(0, path); save() }
        rescan()
    }

    @Synchronized fun addFolder(path: String) {
        if (path !in saved.folders) { saved.folders += path; save() }
        rescan()
    }

    /** Forget a remembered file or folder. Never deletes anything on disk. */
    @Synchronized fun forget(path: String) {
        if (saved.files.remove(path) || saved.folders.remove(path)) save()
        rescan()
    }

    val folders: List<String> @Synchronized get() = saved.folders.toList()

    private var again = false

    /** Asynchronous: scanning a large stick must not stall the game. Requests made during a
     * scan trigger one more pass so no change is lost. */
    @Synchronized fun rescan() {
        if (scanning) { again = true; return }
        scanning = true
        val files = saved.files.toList()
        val folders = saved.folders.toList()
        Thread.ofVirtual().name("unicraft-iso-scan").start {
            try { entries = scan(files, folders) } catch (e: Exception) { log.warn("ISO scan failed", e) }
            synchronized(this) {
                scanning = false
                if (again) { again = false; rescan() }
            }
        }
    }

    private fun scan(files: List<String>, folders: List<String>): List<Entry> {
        val found = LinkedHashMap<String, Entry>()
        fun add(p: Path, origin: String) {
            val key = runCatching { p.toRealPath().toString() }.getOrDefault(p.toString())
            if (key in found) return
            val present = p.isRegularFile()
            val size = if (present) runCatching { Files.size(p) }.getOrDefault(0L) else 0L
            found[key] = Entry(p.toString(), size, if (present) arch(p, size) else guess(p.name), present, origin)
        }
        fun walk(root: Path, origin: String) {
            if (!root.isDirectory()) return
            runCatching {
                Files.walk(root, 3).use { s ->
                    s.filter { it.isRegularFile() && it.extension.equals("iso", true) && !it.name.startsWith(".") }
                        .limit(500).forEach { add(it, origin) }
                }
            }
        }
        files.forEach { add(Path.of(it), "Added") }
        folders.forEach { walk(Path.of(it), "Folder ${Path.of(it).name}") }
        runCatching {
            Files.list(Path.of("/Volumes")).use { s -> s.toList() }
                .filter { it.name !in setOf("Macintosh HD", "Recovery") && !it.name.startsWith(".") &&
                    !it.name.startsWith("com.apple") && runCatching { !Files.isSymbolicLink(it) }.getOrDefault(false) }
                .forEach { walk(it, "Volume ${it.name}") }
        }
        return found.values.sortedWith(compareBy({ !it.present }, { it.name.lowercase() }))
    }

    private fun guess(name: String): IsoArch {
        val n = name.lowercase()
        return when {
            Regex("aarch64|arm64").containsMatchIn(n) -> IsoArch.ARM64
            Regex("x86_64|amd64|x64|64bit|x86-64").containsMatchIn(n) -> IsoArch.X86_64
            Regex("i386|i486|i586|i686|32bit|x86").containsMatchIn(n) -> IsoArch.X86
            else -> IsoArch.UNKNOWN
        }
    }

    /** The EFI boot loader names the architecture; fall back to the file name. Read-only. */
    fun arch(p: Path, size: Long): IsoArch {
        val key = "$p|$size|${runCatching { Files.getLastModifiedTime(p).toMillis() }.getOrDefault(0)}"
        return archCache.getOrPut(key) { runCatching { efiArch(p) }.getOrNull() ?: guess(p.name) }
    }

    private fun efiArch(p: Path): IsoArch? = RandomAccessFile(p.toFile(), "r").use { f ->
        val sector = 2048L
        fun read(lba: Long, length: Int): ByteArray {
            val data = ByteArray(length)
            f.seek(lba * sector)
            f.readFully(data)
            return data
        }
        fun int(b: ByteArray, at: Int) = (b[at].toInt() and 255) or ((b[at + 1].toInt() and 255) shl 8) or
            ((b[at + 2].toInt() and 255) shl 16) or ((b[at + 3].toInt() and 255) shl 24)
        val pvd = read(16, 2048)
        if (pvd[0].toInt() != 1 || String(pvd, 1, 5) != "CD001") return null
        // Directory records: length, extent at +2, size at +10, flags at +25, name at +33.
        fun list(lba: Int, length: Int): List<Triple<String, Int, Int>> {
            val out = mutableListOf<Triple<String, Int, Int>>()
            val data = read(lba.toLong(), length.coerceAtMost(64 * 2048))
            var i = 0
            while (i < data.size) {
                val len = data[i].toInt() and 255
                if (len == 0) { i = (i / 2048 + 1) * 2048; continue }
                if (i + 33 > data.size) break
                val nameLen = data[i + 32].toInt() and 255
                val name = String(data, i + 33, nameLen.coerceAtMost(data.size - i - 33)).substringBefore(';').uppercase()
                out += Triple(name, int(data, i + 2), int(data, i + 10))
                i += len
            }
            return out
        }
        val root = list(int(pvd, 156 + 2), int(pvd, 156 + 10))
        val efi = root.firstOrNull { it.first == "EFI" } ?: return null
        val boot = list(efi.second, efi.third).firstOrNull { it.first == "BOOT" } ?: return null
        val names = list(boot.second, boot.third).map { it.first }
        when {
            names.any { it.startsWith("BOOTAA64") } -> IsoArch.ARM64
            names.any { it.startsWith("BOOTX64") } -> IsoArch.X86_64
            names.any { it.startsWith("BOOTIA32") } -> IsoArch.X86
            else -> null
        }
    }
}
