package com.orinel.unicraft.client

import com.mojang.blaze3d.platform.NativeImage
import com.mojang.renderpearl.api.textures.FilterMode
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.textures.GpuTexture
import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.ExternalTextureProvider
import net.minecraft.client.renderer.texture.TextureResources
import net.minecraft.resources.Identifier
import org.slf4j.LoggerFactory

// Owned by the render thread. ExternalTextureProvider does not release its handle.
class WindowTexture(private val slot: Int) {
    val id = Identifier.fromNamespaceAndPath("unicraft", "window_$slot")
    val material by lazy { PanelMaterial.create(id) }
    private val logger = LoggerFactory.getLogger("unicraft")
    private var image: NativeImage? = null
    private var resources: TextureResources? = null
    private var uploads: PanelUploads? = null

    private fun retire(texture: TextureResources?) {
        val staging = uploads
        uploads = null
        if (texture != null) RenderSystem.queueFencedTask {
            staging?.close()
            texture.close()
        }
    }

    private var warned = false
    val ready get() = resources != null
    val size get() = resources?.texture()?.let { it.getWidth(0).toLong() shl 32 or it.getHeight(0).toLong() } ?: 0L
    val aspect get() = resources?.texture()?.let { it.getWidth(0).toFloat() / it.getHeight(0) } ?: 1f

    fun opaqueAt(u: Double, v: Double): Boolean {
        // Leave the latest native frame pending if the GPU is still using both buffers.
        if (uploads?.available() == false) return ready
        val pixels = image ?: return false
        val x = (u*pixels.width).toInt().coerceIn(0,pixels.width-1)
        val y = (v*pixels.height).toInt().coerceIn(0,pixels.height-1)
        return (pixels.getPixelBytes().get(4*(y*pixels.width+x)+3).toInt() and 255) > 8
    }

    fun update(): Boolean {
        val size = NativeBridge.frameSize(slot)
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

        // Leave the latest native frame pending if the GPU is still using both buffers.
        if (uploads?.available() == false) return ready
        val pixels = image?.takeIf { it.width == width && it.height == height }
            ?: NativeImage(NativeImage.Format.RGBA, width, height, false).also {
                image?.close()
                image = it
            }

        val result = NativeBridge.copyFrame(slot, pixels.getPixelBytes(), width, height)
        if (result != 1) {
            if (result < 0 && !warned) {
                logger.warn("Could not copy capture frame (code {})", result)
                warned = true
            }
            return resources != null
        }

        val current = resources
        if (current == null || current.texture().getWidth(0) != width || current.texture().getHeight(0) != height) {
            val texture = device.createTexture({ "Unicraft Window" },
                GpuTexture.USAGE_COPY_DST or GpuTexture.USAGE_TEXTURE_BINDING,
                GpuFormat.RGBA8_UNORM, width, height, 1, 1)
            val next = TextureResources(texture, device.createTextureView(texture),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR))
            retire(current)
            uploads = PanelUploads(device, width * height * 4)
            Minecraft.getInstance().textureManager.registerProvider(id, ExternalTextureProvider(next))
            resources = next
        }
        uploads!!.upload(pixels.getPixelBytes(), resources!!.texture(), width, height)
        return true
    }

    fun close() {
        if (ready) Minecraft.getInstance().textureManager.release(id)
        image?.close()
        image = null
        retire(resources)
        resources = null
    }
}
