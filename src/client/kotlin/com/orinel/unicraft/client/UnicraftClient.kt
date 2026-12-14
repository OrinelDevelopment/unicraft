package com.orinel.unicraft.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents

object UnicraftClient : ClientModInitializer {
    override fun onInitializeClient() {
        if (!System.getProperty("os.name").startsWith("Mac")) return
        NativeBridge.load()
        check(NativeBridge.getVersion() == 3) { "Rebuild Unicraft with native/build.sh" }
        LevelRenderEvents.COLLECT_SUBMITS.register { WindowRenderer.render(it) }
        ClientLifecycleEvents.CLIENT_STOPPING.register {
            Desktop.clear()
        }
    }
}
