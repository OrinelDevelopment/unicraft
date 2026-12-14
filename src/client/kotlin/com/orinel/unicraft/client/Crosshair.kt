package com.orinel.unicraft.client

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonInfo
import net.minecraft.client.input.MouseButtonEvent

/** Grabbed mouse path. The shared gesture handler is never installed as a GUI here. */
object Crosshair {
    private var target: InteractionScreen? = null
    var hover: SurfaceHit? = null
        private set
    private var consumed = 0
    private var lastButton = 0
    private var lastPress = 0L
    private var retry = 0L
    private var lastMotion = 0L
    private var lastPoint: SurfaceHit? = null

    private fun available(): Boolean {
        val mc = Minecraft.getInstance()
        return Keys.ready && mc.level != null && mc.player?.isAlive == true && mc.isWindowActive &&
            mc.gui.screen() == null && mc.gui.overlay() == null && mc.mouseHandler.isMouseGrabbed &&
            Placement.panel == null
    }

    fun detach(panel: Panel) { if (target?.panel === panel) reset() }
    val resizing get() = target?.takeIf { it.resizing != 0 }

    @JvmStatic fun reset() {
        val old = target
        target = null
        hover = null
        lastPoint = null
        lastButton = 0
        old?.removed()
    }

    private fun select(panel: Panel): InteractionScreen {
        val old = target
        if (old?.panel === panel) return old
        reset()
        return InteractionScreen(panel, false, true).also { target = it }
    }

    fun capture(panel: Panel) {
        if (available()) select(panel).capture()
    }

    @JvmStatic fun key(event: KeyEvent, action: Int): Boolean {
        val t = target ?: return false
        if (!available()) { reset(); return false }
        if (event.isEscape && !event.hasShiftDown() && (t.keyboardCaptured || t.dragging)) {
            if (action == 1) reset()
            return true
        }
        if (action == 1 && Keys.isControl(event) && t.keyboardCaptured) { reset(); return true }
        if (!t.keyboardCaptured && Keys.isKeyboard(event)) return false
        if (action != 0) t.checkTextFocus()
        if (!t.keyboardCaptured) return false
        if (action == 0) t.keyReleased(event) else t.keyPressed(event)
        return true
    }

    @JvmStatic fun text(event: CharacterEvent): Boolean {
        val t = target ?: return false
        return t.keyboardCaptured && available() && t.charTyped(event)
    }

    @JvmStatic fun indicator(g: GuiGraphicsExtractor) {
        target?.drawIndicator(g)
    }

    @JvmStatic fun button(info: MouseButtonInfo, action: Int): Boolean {
        val b = info.button()
        if (b !in 1..3) return false
        val bit = 1 shl b
        if (action == 0) {
            if (consumed and bit == 0) return false
            consumed = consumed and bit.inv()
            if (!available()) reset() else target?.releaseAtCenter(b, Spatial.pick())
            return true
        }
        consumed = consumed and bit.inv()
        if (!available()) return false
        if (target?.dragging == true) { consumed = consumed or bit; return true }
        if (b == 2) {
            if (!info.hasShiftDown()) return false
            reset()
            if (!PanelHotbar.toggle(Minecraft.getInstance())) return false
            consumed = consumed or bit
            return true
        }
        val point = Spatial.pick() ?: return false
        if (info.hasShiftDown() && b == 3 && point.panel.monitor != null) return false
        val ray = Spatial.ray() ?: return false
        consumed = consumed or bit
        val t = select(point.panel)
        val now = System.nanoTime()
        val twice = b == lastButton && now - lastPress < 250_000_000L
        lastButton = b
        lastPress = now
        t.beginPress(point, ray, MouseButtonEvent(0.0,0.0,info), twice)
        return true
    }

    @JvmStatic fun scroll(x: Double, y: Double): Boolean {
        if (!available() || Minecraft.getInstance().hasShiftDown()) return false
        if (target?.dragging == true) return true
        val point = Spatial.pick() ?: return false
        if (point.region == Region.CONTENT) select(point.panel).wheel(point,x,y)
        return true
    }

    fun tick() {
        if (target == null) return
        if (!available()) reset() else target?.tick()
    }

    /** Called with the current view matrix, even if SDL emitted no cursor motion. */
    fun frame() {
        if (!available() || (Desktop.panels.isEmpty() && Desktop.monitors.isEmpty())) {
            if (target != null) reset()
            hover = null
            return
        }
        val point = Spatial.pick()
        hover = point
        val current = target
        if (current?.dragging == true) {
            current.dragAtCenter(point)
            return
        }
        if (point == null || point.panel !== current?.panel || point.region != Region.CONTENT) {
            if (current != null && (!current.keyboardCaptured || point == null || point.panel !== current.panel)) {
                reset()
                hover = point
            }
            if (point?.region != Region.CONTENT) return
        }
        val now = System.nanoTime()
        if (now < retry || now - lastMotion < 16_000_000L) return
        val prev = lastPoint
        if (prev?.panel === point.panel && kotlin.math.abs(prev.u-point.u) < 0.0001 &&
            kotlin.math.abs(prev.v-point.v) < 0.0001) return
        val t = select(point.panel)
        hover = point
        lastMotion = now
        if (t.move(point)) lastPoint = point else retry = now + 500_000_000L
    }
}
