package com.orinel.unicraft.client

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.FilterMode
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.texture.ExternalTextureProvider
import net.minecraft.client.renderer.texture.TextureResources
import net.minecraft.resources.Identifier

/**
 * App icons (from the running app) and SF Symbols for displays and VMs, rendered natively
 * once at 64 px and kept as GUI textures. Keyed by bundle ID or app name so icons survive
 * app restarts; unknown apps get a lettered tile.
 */
object Icons {
    data class Key(val id: String, val pid: Int)
    val DISPLAY = Key("sym:display", 0)
    val VM = Key("sym:cpu", 0)
    private const val SIZE = 64
    private val loaded = mutableMapOf<String, Identifier?>()
    private var serial = 0

    private fun texture(key: Key): Identifier? {
        loaded[key.id]?.let { return it }
        val symbol = key.id.takeIf { it.startsWith("sym:") }?.removePrefix("sym:")
        if (symbol == null && key.pid <= 0) return null  // Offline: no running app to ask yet.
        val image = NativeImage(NativeImage.Format.RGBA, SIZE, SIZE, false)
        if (NativeBridge.icon(key.pid, symbol, SIZE, image.getPixelBytes()) != 1) {
            image.close()
            loaded[key.id] = null
            return null
        }
        val id = Identifier.fromNamespaceAndPath("unicraft", "icon_${serial++}")
        val resources = TextureResources.from2dImage({ "Unicraft icon" }, image,
            RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR))
        Minecraft.getInstance().textureManager.registerProvider(id, ExternalTextureProvider(resources))
        image.close()
        loaded[key.id] = id
        return id
    }

    /** Draws an icon, or a lettered tile when none is available. */
    fun draw(g: GuiGraphicsExtractor, font: Font, key: Key, label: String, x: Int, y: Int, size: Int) {
        val id = texture(key)
        if (id != null) {
            g.blit(id, x, y, x + size, y + size, 0f, 1f, 0f, 1f)
            return
        }
        g.fill(x, y, x + size, y + size, 0xff2f3b4a.toInt())
        val letter = label.trim().firstOrNull()?.uppercase() ?: "?"
        g.centeredText(font, letter, x + size / 2, y + (size - 8) / 2, 0xffd6e2ea.toInt())
    }

    /** Releases textures (resource reload or shutdown). Icons re-render on demand. */
    fun clear() {
        val manager = Minecraft.getInstance().textureManager
        loaded.values.filterNotNull().forEach { manager.release(it) }
        loaded.clear()
    }
}
