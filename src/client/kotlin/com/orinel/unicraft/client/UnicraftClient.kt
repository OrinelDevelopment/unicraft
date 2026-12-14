package com.orinel.unicraft.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents

object UnicraftClient : ClientModInitializer {
    override fun onInitializeClient() {
        if (!System.getProperty("os.name").startsWith("Mac")) return
        NativeBridge.load()
        check(NativeBridge.getVersion() == 2) { "Rebuild Unicraft with native/build.sh" }
        // ScreenCaptureKit requires an initialized macOS window server connection.
        ClientLifecycleEvents.CLIENT_STARTED.register { check(NativeBridge.initialize() == 0) }
        LevelRenderEvents.COLLECT_SUBMITS.register { WindowRenderer.render(it) }
        ClientLifecycleEvents.CLIENT_STOPPING.register {
            NativeBridge.stop()
            WindowTexture.close()
        }
    }
}
