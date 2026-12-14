package com.orinel.unicraft.client

import com.mojang.renderpearl.api.buffers.GpuBuffer
import com.mojang.renderpearl.api.commands.GpuFence
import com.mojang.renderpearl.api.device.GpuDevice
import com.mojang.renderpearl.api.textures.GpuTexture
import java.nio.ByteBuffer

/** Render-thread only. Never recycle a staging allocation until its submission has completed. */
internal class PanelUploads(private val device: GpuDevice, private val bytes: Int) : AutoCloseable {
    private val buffers = arrayOfNulls<GpuBuffer>(2)
    private val fences = arrayOfNulls<GpuFence>(2)
    private var index = 0

    fun available(): Boolean {
        val fence = fences[index] ?: return true
        if (!fence.awaitCompletion(0L)) return false
        fence.close()
        fences[index] = null
        return true
    }

    fun upload(data: ByteBuffer, target: GpuTexture, width: Int, height: Int) {
        check(fences[index] == null && data.remaining() == bytes)
        val buffer = buffers[index] ?: device.createBuffer(
            { "Unicraft panel upload" }, GpuBuffer.USAGE_COPY_SRC or GpuBuffer.USAGE_MAP_WRITE, bytes.toLong()
        ).also { buffers[index] = it }
        buffer.map(false, true).use { it.data().put(data) }
        val encoder = device.createCommandEncoder()
        encoder.copyBufferToTexture(buffer.slice(), 0, 0, width, height, target, 0, 0, width, height, 0, 0)
        fences[index] = encoder.createFence()
        index = 1 - index
    }

    /** Called only by a fenced retirement callback after the last upload and draw. */
    override fun close() {
        fences.forEach { it?.close() }
        buffers.forEach { it?.close() }
    }
}
