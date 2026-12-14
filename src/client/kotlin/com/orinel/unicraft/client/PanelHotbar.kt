package com.orinel.unicraft.client

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor

/** Client-only bindings. Never replace an inventory stack or send a pick-block packet. */
object PanelHotbar {
    fun stored(slot: Int) = Desktop.panels.firstOrNull { it.hotbar == slot }

    fun store(panel: Panel, slot: Int): Boolean {
        if (slot !in 0..8 || panel.monitor != null || panel !in Desktop.panels ||
            panel.minimized || panel.hotbar != null || stored(slot) != null) return false
        panel.hotbar = slot
        return true
    }

    fun toggle(mc: Minecraft): Boolean {
        val slot = mc.player?.inventory?.selectedSlot ?: return false
        val saved = stored(slot)
        if (saved != null) {
            if (saved.source == null) mc.gui.setScreen(DeskScreen(saved))
            else Placement.start(saved, false)
            return true
        }
        val panel = Spatial.pick()?.panel ?: return false
        if (!store(panel,slot)) return false
        Layouts.save()
        Placement.hint("Window in slot ${slot+1}  ·  Shift + middle-click to place")
        return true
    }

    @JvmStatic fun draw(g: GuiGraphicsExtractor) {
        val panels = Desktop.panels
        for (i in panels.indices) {
            val slot = panels[i].hotbar ?: continue
            val x = g.guiWidth()/2 - 90 + 20*slot
            val y = g.guiHeight()-22
            g.fill(x+3,y-5,x+17,y+1,0xff122f45.toInt())
            g.fill(x+4,y-4,x+16,y,0xff61dfff.toInt())
            g.fill(x+5,y-2,x+15,y,0xff21628b.toInt())
        }
    }
}
