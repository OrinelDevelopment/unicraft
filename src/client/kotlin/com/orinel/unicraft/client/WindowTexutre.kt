package com.orinel.unicraft.client

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.ExternalTextureProvider
import net.minecraft.client.renderer.texture.TextureResources
import net.minecraft.resources.Identifier
import org.slf4j.LoggerFactory

// Owned by the render thread. ExternalTextureProvider does not release its handle.
object WindowTexture {
    val id = Identifier.fromNamespaceAndPath("unicraft", "window")
    private val logger = LoggerFactory.getLogger("unicraft")
    private var image: NativeImage? = null
    private var resources: TextureResources? = null
    private var warned = false

    fun update(): Boolean {
        val size = NativeBridge.frameSize()
        if (size == 0L) return resources != null

        val width = (size ushr 32).toInt()
        val height = size.toInt()
        val device = RenderSystem.getDevice()
        val limit = device.deviceInfo.limits().maxTextureSize()
        if (width !in 1..limit || height !in 1..limit || width.toLong() * height > Int.MAX_VALUE / 4) {
            if (!warned) logger.warn("Unsupported capture size {}x{}", width, height)
            warned = true
            return resources != null
        }

        val pixels = image?.takeIf { it.width == width && it.height == height }
            ?: NativeImage(NativeImage.Format.RGBA, width, height, false).also {
                image?.close()
                image = it
            }

        val result = NativeBridge.copyFrame(pixels.getPixelBytes(), width, height)
        if (result != 1) {
            if (result < 0 && !warned) {
                logger.warn("Could not copy capture frame (code {})", result)
                warned = true
            }
            return resources != null
        }

        val current = resources
        if (current == null || current.texture().getWidth(0) != width || current.texture().getHeight(0) != height) {
            // from2dImage already uploads the first frame.
            val next = TextureResources.from2dImage({ "Unicraft Window" }, pixels)
            Minecraft.getInstance().textureManager.registerProvider(id, ExternalTextureProvider(next))
            resources = next
            current?.close()
            logger.info("Live window texture {}x{}", width, height)
        } else {
            pixels.writeToGpuTexture(device.createCommandEncoder(), current.texture())
        }
        return true
    }

    fun close() {
        image?.close()
        image = null
        resources?.close()
        resources = null
    }
}
