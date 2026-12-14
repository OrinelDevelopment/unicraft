package com.orinel.unicraft.client

import net.minecraft.client.Minecraft
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.StandardCopyOption

enum class KeyboardMode {
    SHORTCUT, TEXT_FIELDS, CLICK;

    fun next() = entries[(ordinal + 1) % entries.size]
    fun probe(kind: SourceKind) = this == TEXT_FIELDS && kind != SourceKind.VM
}

/** Global, user-editable preferences. Stored in config/unicraft/settings.json. */
data class Settings(
    var streams: Int = 8,
    var maxFps: Int = 60,
    var maxEdge: Int = 3840,
    var adaptive: Boolean = true,
    var frames: Boolean = true,
    var vmCpus: Int = 4,
    var vmMemoryGb: Int = 4,
    var vmDiskGb: Int = 32,
    var nativeResize: Boolean = false,
    var keyboardMode: KeyboardMode? = KeyboardMode.SHORTCUT,
) {
    fun sanitize() = apply {
        if (keyboardMode == null) keyboardMode = KeyboardMode.SHORTCUT
        streams = streams.coerceIn(1, Desktop.SLOTS)
        maxFps = maxFps.coerceIn(5, 120)
        maxEdge = maxEdge.coerceIn(640, 7680)
        val cores = Runtime.getRuntime().availableProcessors()
        vmCpus = vmCpus.coerceIn(1, cores)
        val gb = (java.lang.management.ManagementFactory.getOperatingSystemMXBean()
            as? com.sun.management.OperatingSystemMXBean)?.totalMemorySize?.div(1L shl 30)?.toInt() ?: 8
        vmMemoryGb = vmMemoryGb.coerceIn(1, maxOf(1, gb - 2))
        vmDiskGb = vmDiskGb.coerceIn(2, 2048)
    }

    companion object {
        private val log = LoggerFactory.getLogger("unicraft")
        var current = Settings()
            private set

        private val file get() = Minecraft.getInstance().gameDirectory.toPath().resolve("config/unicraft/settings.json")

        fun load() {
            current = runCatching {
                Desktop.json.fromJson(Files.readString(file), Settings::class.java) ?: Settings()
            }.getOrElse { Settings() }.sanitize()
        }

        fun save() {
            current.sanitize()
            runCatching {
                Files.createDirectories(file.parent)
                val tmp = Files.createTempFile(file.parent, "settings-", ".tmp")
                try {
                    Files.writeString(tmp, Desktop.json.toJson(current))
                    Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } finally { Files.deleteIfExists(tmp) }
            }.onFailure { log.warn("Could not save Unicraft settings", it) }
        }
    }
}
