package com.orinel.unicraft.client

import java.nio.ByteBuffer
import java.nio.file.Files

object NativeBridge {
    fun load() {
        val library = Files.createTempFile("unicraft-", ".dylib")
        try {
            checkNotNull(javaClass.getResourceAsStream("/native/macos/libunicraft.dylib")) {
                "This build has no macOS library. Build the mod on macOS."
            }.use { input -> Files.newOutputStream(library).use { input.copyTo(it) } }
            System.load(library.toAbsolutePath().toString())
        } finally {
            // dyld retains the open mapping. No executable files are cached across launches.
            Files.deleteIfExists(library)
        }
    }

    external fun initialize(): Int
    external fun getVersion(): Int
    external fun stop()

    // High 32 bits = width, low 32 bits = height. Zero means no pending frame.
    external fun frameSize(): Long
    external fun copyFrame(buffer: ByteBuffer, width: Int, height: Int): Int
}
