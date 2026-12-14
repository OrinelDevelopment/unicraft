package com.orinel.unicraft.client

import net.fabricmc.api.ClientModInitializer
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents

object UnicraftClient : ClientModInitializer {
    override fun onInitializeClient() {
        if (!System.getProperty("os.name").startsWith("Mac")) return
        NativeBridge.load()
        check(NativeBridge.getVersion() == 4) { "Rebuild Unicraft with native/build.sh" }
        val manage = KeyMappingHelper.registerKeyMapping(
            KeyMapping("key.unicraft.manage", InputConstants.KEY_U, KeyMapping.Category.MISC)
        )
        ClientTickEvents.END_CLIENT_TICK.register { client ->
            Layouts.sync(client)
            Placement.tick(client)
            while (manage.consumeClick()) {
                if (client.player != null && client.gui.screen() == null) client.gui.setScreen(DeskScreen())
            }
        }
        LevelRenderEvents.COLLECT_SUBMITS.register { WindowRenderer.render(it) }
        ClientLifecycleEvents.CLIENT_STOPPING.register {
            Desktop.clear()
        }
    }
}
