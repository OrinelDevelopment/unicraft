package com.orinel.unicraft.client

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import kotlin.math.roundToInt

// The empty Screen releases the Minecraft cursor while world rendering continues.
class InteractionScreen private constructor(internal val panel: Panel) : Screen(text("Window control")) {
    companion object {
        @JvmStatic fun request(panel: Panel) {
            val mc = Minecraft.getInstance()
            val source = panel.source ?: return
            if (!panel.texture.ready || NativeBridge.status(panel.slot) != 1) {
                Placement.hint("Waiting for a live frame")
                return
            }
            val consent = ConfirmScreen({ yes ->
                val valid = panel in Desktop.panels && source === panel.source
                mc.gui.setScreen(if (yes && valid) InteractionScreen(panel) else null)
            },text("Allow input for this session?"),
                text("Clicks, drags, scrolling, typing and shortcuts will go to ${source.label.take(80)} (#${source.id}). " +
                    "Requires Accessibility access. Esc or Ctrl+I stops control."),
                text("Allow once"),text("Cancel"))
            mc.gui.setScreen(consent)
            consent.setDelay(10)
        }
    }

    private val source = panel.source
    private var result = 0
    private var held = 0
    private var lastHit: SurfaceHit? = null
    private var shortcut = false

    override fun isPauseScreen() = false
    override fun isInputCaptured() = result == 1
    override fun extractBackground(graphics: GuiGraphicsExtractor) {}
    override fun extractRenderState(graphics: GuiGraphicsExtractor) {}

    override fun added() {
        result = if (valid()) NativeBridge.input(panel.slot,0,0.0,0.0,0) else -1
        if (result == 1) minecraft.textInputManager().startTextInput(this)
    }

    private fun valid() = minecraft.isWindowActive && minecraft.level != null &&
        panel in Desktop.panels && source != null && panel.source === source &&
        panel.texture.ready && NativeBridge.status(panel.slot) == 1

    override fun removed() {
        NativeBridge.input(panel.slot,-1,0.0,0.0,0)
        minecraft.textInputManager().stopTextInput(this)
        result = -1
        held = 0
    }

    override fun tick() {
        if (result == 1 && valid()) return
        val message = when(result) {
            -2 -> "Allow macOS Accessibility access for the game host"
            -3 -> "Focus the selected window in its app first"
            else -> "Window control ended"
        }
        org.slf4j.LoggerFactory.getLogger("unicraft").info("Window control ended (result {}, active {}, status {})",
            result, minecraft.isWindowActive, NativeBridge.status(panel.slot))
        onClose()
        Placement.hint(message)
    }

    private fun send(kind: Int, key: Int, hit: SurfaceHit? = null) {
        if (result != 1) return
        if (!valid()) { onClose(); return }
        result = NativeBridge.input(panel.slot,kind,hit?.u ?: 0.0,hit?.v ?: 0.0,key)
        if (result != 1) tick()
    }

    private fun hit(x: Double, y: Double): SurfaceHit? {
        val u = x/width
        val v = y/height
        if (held == 0) return Spatial.pick(u,v)?.takeIf { it.panel === panel }
        val ray = Spatial.ray(u,v) ?: return lastHit
        return Spatial.intersect(ray,panel,true) ?: lastHit
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (held != 0 || (!event.isLeftMouse && !event.isRightMouse)) return true
        val point = hit(event.x(),event.y()) ?: return true
        held = event.button()
        lastHit = point
        send(if (event.isLeftMouse) 1 else 2,if (doubleClick) 2 else 1,point)
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (held == event.button()) hit(event.x(),event.y())?.let { lastHit = it; send(5,0,it) }
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (held == event.button()) {
            hit(event.x(),event.y())?.let { send(6,0,it) }
            held = 0
            lastHit = null
        }
        return true
    }

    override fun mouseScrolled(x: Double, y: Double, scrollX: Double, scrollY: Double): Boolean {
        if (held == 0) hit(x,y)?.let {
            fun units(delta: Double) = (100*delta).roundToInt().coerceIn(-32767,32767) and 65535
            send(7,units(scrollX) shl 16 or units(scrollY),it)
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (event.isEscape || (event.key() == InputConstants.KEY_I && event.hasControlDown())) {
            if (!event.repeat()) onClose()
            return true
        }
        val key = event.key()
        val mods = event.modifiers() and 0x0fc3
        shortcut = mods and 0xcc0 != 0
        if ((shortcut && (key in 4..39 || key in 44..56)) || key in 40..43 || key in 74..82) {
            send(4,(mods shl 16) or key)
        }
        return true
    }

    override fun keyReleased(event: KeyEvent): Boolean {
        shortcut = false
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (!shortcut && event.codepoint() >= 32 && !Character.isISOControl(event.codepoint())) send(3,event.codepoint())
        return true
    }
}
