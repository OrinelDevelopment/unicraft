package com.orinel.unicraft.client

import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents

object UnicraftClient : ClientModInitializer {
    override fun onInitializeClient() {
        if (!System.getProperty("os.name").startsWith("Mac")) return
        NativeBridge.load()
        check(NativeBridge.getVersion() == NativeBridge.ABI) { "Rebuild Unicraft with native/build.sh" }
        Keys.register()
        HardwareClient.registerClient()
        ClientLifecycleEvents.CLIENT_STARTED.register { Settings.load(); IsoLibrary.load() }
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            Layouts.sync(client)
            Placement.tick(client)
            Crosshair.tick()
            Reconnect.tick()
            SourceCatalog.tick()
            Vms.tick()
            while (Keys.manage.consumeClick()) {
                val screen = client.gui.screen()
                if (client.player != null && (screen == null || screen is InteractionScreen && !screen.keyboardCaptured))
                    client.gui.setScreen(DeskScreen())
            }
        }
        LevelRenderEvents.COLLECT_SUBMITS.register { WindowRenderer.render(it) }
        ClientLifecycleEvents.CLIENT_STOPPING.register {
            Desktop.clear()
            Vms.shutdown()
        }
    }
}
