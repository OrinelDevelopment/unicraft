package com.orinel.unicraft.client

import java.nio.ByteBuffer
import java.nio.file.Files

object NativeBridge {
    const val ABI = 5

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

    external fun refresh()
    external fun listSources(): ByteArray?
    /** kind: 0 window, 1 display. Returns 1 when the stream was started. */
    external fun open(slot: Int, kind: Int, id: Int, pid: Int, limit: Int, fps: Int): Int
    /** A VM framebuffer exported by the helper through shared memory. */
    external fun openShared(slot: Int, path: String, fps: Int): Int
    /** Modal macOS file chooser. Null when cancelled. */
    external fun chooseFile(title: String): String?
    /** Modal macOS folder chooser. Null when cancelled. */
    external fun chooseDirectory(title: String): String?
    /** App icon (pid > 0) or white SF Symbol as straight-alpha RGBA, size×size. 1 on success. */
    external fun icon(pid: Int, symbol: String?, size: Int, buffer: ByteBuffer): Int
    external fun status(slot: Int): Int
    /** 0 running, 1 source closed or disconnected, 2 capture error, 3 stopped by Unicraft. */
    external fun stopReason(slot: Int): Int
    external fun tune(slot: Int, limit: Int, fps: Int)
    /** Global top-left bounds in points: x, y, width, height. Zeros when unavailable. */
    external fun bounds(slot: Int): DoubleArray?
    external fun close(slot: Int)
    external fun getVersion(): Int
    external fun stop()
    /** 1 delivered, 0 dropped during a transient check, negative ends the session. */
    external fun input(slot: Int, kind: Int, x: Double, y: Double, key: Int): Int
    /** Window management, see WindowOp. 1 done, 0 nothing to do, -1 unavailable, -2 no permission. */
    external fun manage(slot: Int, op: Int, width: Double, height: Double, edges: Int): Int

    // High 32 bits = width, low 32 bits = height. Zero means no pending frame.
    external fun frameSize(slot: Int): Long
    external fun copyFrame(slot: Int, buffer: ByteBuffer, width: Int, height: Int): Int
}

enum class WindowOp(val code: Int) { RESIZE(1), MINIMIZE(2), RESTORE(3), MAXIMIZE(4), CLOSE(5), RAISE(6) }
