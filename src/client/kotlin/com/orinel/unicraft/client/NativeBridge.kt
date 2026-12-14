package com.orinel.unicraft.client

import java.nio.ByteBuffer

object NativeBridge {
    fun load(path: String) = System.load(path)

    external fun initialize(): Int
    external fun getVersion(): Int
    external fun stop()

    // High 32 bits = width, low 32 bits = height. Zero means no pending frame.
    external fun frameSize(): Long
    external fun copyFrame(buffer: ByteBuffer, width: Int, height: Int): Int
}
