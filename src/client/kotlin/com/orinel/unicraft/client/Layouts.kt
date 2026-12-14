package com.orinel.unicraft.client

import net.minecraft.client.Minecraft
import net.minecraft.world.level.storage.LevelResource
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat

// Persist only geometry and capture preferences. Window IDs can be reused by macOS.
data class Layout(
    val x: Double, val y: Double, val z: Double, val yaw: Float, val pitch: Float,
    val width: Float, val limit: Int, val fps: Int, val roll: Float = 0f
) {
    fun panel(slot: Int): Panel {
        require(listOf(x,y,z).all { it.isFinite() } && yaw.isFinite() && pitch.isFinite() && roll.isFinite())
        return Panel(slot).also {
            it.x = x
            it.y = y
            it.z = z
            it.yaw = yaw % 360
            it.pitch = pitch % 360
            it.roll = roll % 360
            it.width = width.coerceAtLeast(0.001f).also { size -> require(size.isFinite()) }
            it.limit = limit.takeIf { cap -> cap in Desktop.limits } ?: 1280
            it.fps = fps.takeIf { rate -> rate in Desktop.rates } ?: 30
        }
    }
}

object Layouts {
    private val log = LoggerFactory.getLogger("unicraft")
    private var world: Any? = null
    private var file: Path? = null
    var warning = ""
        private set

    fun sync(mc: Minecraft) {
        val level = mc.level
        if (world === level) return
        Desktop.clear()
        world = level
        warning = ""
        file = null
        if (level == null) return
        val location = mc.singleplayerServer?.getWorldPath(LevelResource.ROOT)?.toAbsolutePath()?.normalize()
            ?: mc.currentServer?.ip ?: return
        val identity = "$location|\u0000${level.dimension()}"
        val hash = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
        val path = mc.gameDirectory.toPath().resolve("config/unicraft/${HexFormat.of().formatHex(hash)}.json")
        file = path
        if (!Files.isRegularFile(path)) return
        runCatching {
            require(Files.size(path) < 65536)
            Desktop.json.fromJson(Files.readString(path), Array<Layout>::class.java)
                .take(6).mapIndexed { index, layout -> layout.panel(index) }
        }.onSuccess { Desktop.panels.addAll(it) }.onFailure {
            warning = "Layout unreadable. Saving disabled."
            file = null
            log.warn(warning, it)
        }
    }

    fun save() {
        val path = file ?: return
        runCatching {
            Files.createDirectories(path.parent)
            val tmp = Files.createTempFile(path.parent, "layout-", ".tmp")
            try {
                val data = Desktop.panels.map(Panel::layout)
                Files.writeString(tmp, Desktop.json.toJson(data))
                Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            } finally { Files.deleteIfExists(tmp) }
        }.onSuccess { warning = "" }.onFailure {
            warning = "Could not save this layout"
            log.warn(warning,it)
        }
    }
}
