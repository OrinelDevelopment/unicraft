package com.orinel.unicraft.client

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import kotlin.math.min

class InteractionScreen(internal val panel: Panel) : Screen(text("Window control")) {
    private val source = panel.source
    private var result = 0
    private var left = 0
    private var top = 0
    private var w = 0
    private var h = 0

    override fun isPauseScreen() = false
    override fun isInputCaptured() = result == 1

    override fun added() {
        result = if (valid()) NativeBridge.input(panel.slot,0,0.0,0.0,0) else -1
        if (result == 1) minecraft.textInputManager().startTextInput(this)
    }

    private fun valid() = minecraft.isWindowActive && minecraft.level != null &&
        panel in Desktop.panels && source != null && panel.source === source &&
        panel.texture.ready && NativeBridge.status(panel.slot) == 1

    private fun revoke() {
        NativeBridge.input(panel.slot,-1,0.0,0.0,0)
        minecraft.textInputManager().stopTextInput(this)
        if (result == 1) result = -1
    }

    override fun removed() = revoke()
    override fun tick() {
        if (result == 1 && !valid()) revoke()
    }

    override fun onClose() {
        if (panel in Desktop.panels && minecraft.level != null) minecraft.gui.setScreen(DeskScreen(panel))
        else super.onClose()
    }

    private fun send(kind: Int, key: Int, x: Double = 0.0, y: Double = 0.0) {
        if (result != 1) return
        if (!valid()) { revoke(); return }
        result = NativeBridge.input(panel.slot,kind,x,y,key)
        if (result != 1) revoke()
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val x = (event.x()-left)/w
        val y = (event.y()-top)/h
        if (x >= 0 && y >= 0 && x < 1 && y < 1 && (event.isLeftMouse || event.isRightMouse)) {
            send(if (event.isLeftMouse) 1 else 2, if (doubleClick) 2 else 1, x, y)
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (event.isEscape) onClose()
        else if (event.modifiers() == 0 && event.key() in intArrayOf(40,42,43,76,79,80,81,82)) send(4,event.key())
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (event.codepoint() >= 32 && !Character.isISOControl(event.codepoint())) send(3,event.codepoint())
        return true
    }

    override fun extractRenderState(g: GuiGraphicsExtractor) {
        g.fill(0,0,width,height,0xf5101823.toInt())
        g.centeredText(font,font.plainSubstrByWidth(source?.label.orEmpty(),width-24),width/2,10,-1)
        if (result == 1 && panel.texture.ready) {
            val aspect = panel.texture.aspect
            w = min(width-24,((height-54)*aspect).toInt()).coerceAtLeast(1)
            h = (w/aspect).toInt().coerceAtLeast(1)
            left = (width-w)/2
            top = (height-h)/2
            g.blit(panel.texture.id,left,top,left+w,top+h,0f,1f,0f,1f)
        } else {
            val error = when(result) {
                -2 -> "macOS Accessibility access required for Java"
                -3 -> "Focus the target app's window first, then retry"
                else -> "Session ended. Check window and game focus."
            }
            g.centeredText(font,error,width/2,height/2,-1)
        }
        val mode = if (result == 1) "Input enabled" else "Input off"
        g.centeredText(font,"$mode   /   Esc to return",width/2,height-18,0xff63e3cc.toInt())
    }
}
