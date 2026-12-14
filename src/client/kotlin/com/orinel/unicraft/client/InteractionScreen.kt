package com.orinel.unicraft.client

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.KeyMapping
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.world.phys.Vec3
import org.joml.Vector3f
import org.slf4j.LoggerFactory
import kotlin.math.abs
import kotlin.math.roundToInt

/** Routes input to the right backend for a panel's source kind. */
object PanelInput {
    const val BEGIN = 0; const val END = -1; const val LEFT = 1; const val RIGHT = 2; const val TEXT = 3
    const val TEXT_FOCUS = 9
    const val KEY = 4; const val DRAG = 5; const val UP = 6; const val SCROLL = 7; const val MOVE = 8

    fun send(panel: Panel, kind: Int, u: Double = 0.0, v: Double = 0.0, key: Int = 0): Int =
        if (panel.kind == SourceKind.VM) Vms.input(panel, kind, u, v, key)
        else NativeBridge.input(panel.slot, kind, u, v, key)

    /** Keys forwarded without a modifier: Return, Escape, Backspace, Tab, F1–F12, navigation. */
    fun forwards(key: Int, mods: Int, shortcut: Boolean) =
        (shortcut && (key in 4..39 || key in 44..56)) || key in 40..43 || key in 58..69 || key in 73..82

    /** Minecraft modifier bits → native modifier word (Shift 3, Ctrl 192, Alt 768, Cmd 3072). */
    fun modifiers(event: KeyEvent) = event.modifiers() and 0x0fc3
}

// Ctrl+I installs this as a Screen. Ordinary interaction uses the same gesture logic
// without opening a GUI, changing mouse grab or releasing movement keys.
class InteractionScreen internal constructor(val panel: Panel, private val captureOnOpen: Boolean,
                                            private val direct: Boolean = false) : Screen(text("Window control")) {
    companion object {
        private val log = LoggerFactory.getLogger("unicraft")
        var active: InteractionScreen? = null
            private set

        @JvmStatic fun request(panel: Panel) = request(panel, true)

        private fun request(panel: Panel, keyboard: Boolean) {
            val mc = Minecraft.getInstance()
            if (panel.source == null) return
            if (!panel.texture.ready || NativeBridge.status(panel.slot) != 1) {
                Placement.hint("Waiting for a live frame")
                return
            }
            mc.gui.setScreen(InteractionScreen(panel, keyboard))
        }
    }

    private val source = panel.source
    private var result = 0
    private var held = 0
    val dragging get() = held != 0
    private var lastHit: SurfaceHit? = null
    private var shortcut = false
    private var lastMove = 0L
    var hover: SurfaceHit? = null
        private set
    /** Edge bits of an active native resize (consulted to anchor the world rectangle). */
    var resizing = 0
        private set

    // Chrome gestures in the panel's plane at press time.
    private enum class Gesture { NONE, CONTENT, MOVE, RESIZE }
    private var gesture = Gesture.NONE
    private var anchor = Vec3.ZERO
    private var axisX = Vector3f()
    private var axisY = Vector3f()
    private var startBounds: DoubleArray? = null
    private var scaleDrag: PanelScale? = null
    private var startPanel = Vec3.ZERO
    private var lastResize = 0L
    private var sentSize = DoubleArray(2)
    private var nativeWorked = false

    override fun isPauseScreen() = false
    private val captureKeys = CaptureKeys()
    val keyboardCaptured get() = captureKeys.active

    private var probeHit: SurfaceHit? = null
    private var probesLeft = 0
    private var detectedText = false

    internal fun capture(detected: Boolean = false) {
        probeHit = null
        if (keyboardCaptured || !ensureInput()) return
        KeyMapping.releaseAll()
        detectedText = detected
        captureKeys.begin()
        minecraft.textInputManager().startTextInput(this)
    }

    private fun contentPressed(point: SurfaceHit) {
        val mode = Settings.current.keyboardMode ?: KeyboardMode.SHORTCUT
        if (mode == KeyboardMode.CLICK) capture()
        if (!mode.probe(panel.kind) || (keyboardCaptured && !detectedText)) return
        if (detectedText) {
            // Native key events are paired taps. Manual capture stays active until Esc.
            minecraft.textInputManager().stopTextInput(this)
            captureKeys.end()
            detectedText = false
            shortcut = false
        }
        // AppKit processes posted clicks asynchronously. Limit queries to two ticks per click.
        probeHit = point
        probesLeft = 2
    }

    internal fun checkTextFocus() {
        val point = probeHit ?: return
        if (--probesLeft <= 0) probeHit = null
        val code = PanelInput.send(panel, PanelInput.TEXT_FOCUS, point.u, point.v)
        if (code == 1) capture(true)
        if (code < 0) { result = code; probeHit = null }
    }

    override fun init() {
        // Gui.setScreen releases mappings after added(). Restore held movement keys here.
        if (!keyboardCaptured && result == 1) KeyMapping.setAll()
    }

    fun shortcut(event: KeyEvent, action: Int): Boolean {
        if (action == 0) return false
        if ((event.isEscape && (!keyboardCaptured || !event.hasShiftDown())) || Keys.isControl(event)) {
            if (action == 1) onClose()
            return true
        }
        if (probeHit != null && !Keys.isKeyboard(event) && valid()) checkTextFocus()
        if (keyboardCaptured) return false
        if (!Keys.isKeyboard(event)) return Keys.handle(event, action != 1)
        if (action == 1) {
            val mouse = minecraft.mouseHandler
            val aimed = if (held != 0) panel else Spatial.pick(
                mouse.getScaledXPos(minecraft.window)/width,
                mouse.getScaledYPos(minecraft.window)/height
            )?.panel
            if (aimed != null && aimed !== panel) request(aimed) else capture()
        }
        return true
    }

    override fun isInputCaptured() = keyboardCaptured
    override fun extractBackground(graphics: GuiGraphicsExtractor) {}
    override fun extractRenderState(graphics: GuiGraphicsExtractor) = drawIndicator(graphics)

    internal fun drawIndicator(graphics: GuiGraphicsExtractor) {
        if (!keyboardCaptured) return
        val label = "Keyboard  ·  Esc"
        val x = graphics.guiWidth() - font.width(label) - 10
        graphics.fill(x-5, 5, graphics.guiWidth()-5, 20, 0xb014202c.toInt())
        graphics.text(font, label, x, 9, 0xff8fe4da.toInt())
    }

    override fun onClose() {
        if (direct) Crosshair.reset() else super.onClose()
    }

    private fun ensureInput(): Boolean {
        if (!valid()) return false
        if (result == 0) {
            val code = PanelInput.send(panel,PanelInput.BEGIN)
            if (code != 1) {
                if (gesture == Gesture.CONTENT) Placement.hint(if (code == -2)
                    "Allow macOS Accessibility access" else "Window input unavailable")
                return false
            }
            result = 1
        }
        return result == 1
    }

    override fun added() {
        active = this
        result = if (valid()) PanelInput.send(panel, PanelInput.BEGIN) else -1
        if (result == 1) {
            if (captureOnOpen) capture()
            panel.raise()
        }
    }

    private fun valid() = minecraft.isWindowActive && minecraft.level != null && minecraft.player?.isAlive == true &&
        panel.hotbar == null && !panel.minimized && (panel in Desktop.panels || Desktop.monitors.containsValue(panel)) && source != null && panel.source === source &&
        panel.texture.ready && NativeBridge.status(panel.slot) == 1

    override fun removed() {
        if (active === this) active = null
        finishResize()
        if (result != 0) PanelInput.send(panel, PanelInput.END)
        if (keyboardCaptured) minecraft.textInputManager().stopTextInput(this)
        captureKeys.end()
        shortcut = false
        result = -1
        held = 0
    }

    override fun tick() {
        if (direct && result == 0 && valid()) return
        if (result == 1 && valid()) {
            checkTextFocus()
            if (result == 1) return
        }
        val reason = NativeBridge.stopReason(panel.slot)
        log.info("Window control ended (result {}, active {}, status {}, stop {})",
            result, minecraft.isWindowActive, NativeBridge.status(panel.slot), reason)
        val message = when {
            result == -2 -> "Allow macOS Accessibility access for the game host"
            result == -3 -> "Focus the selected window in its app first"
            reason == 1 -> "The source closed"
            !minecraft.isWindowActive -> "Control ended: Minecraft lost focus"
            else -> "Window control ended"
        }
        onClose()
        Placement.hint(message)
    }

    private fun send(kind: Int, key: Int, hit: SurfaceHit? = null): Boolean {
        if (!ensureInput()) return false
        val code = PanelInput.send(panel, kind, hit?.u ?: 0.0, hit?.v ?: 0.0, key)
        // 0: dropped during a brief validation failure (AX timeout, window animation).
        if (code < 0) { result = code; tick() }
        return code == 1
    }

    private fun ray(x: Double, y: Double) = Spatial.ray(x/width, y/height)

    private fun hit(x: Double, y: Double): SurfaceHit? {
        if (held == 0) return Spatial.pick(x/width, y/height)?.takeIf { it.panel === panel }
        val ray = ray(x,y) ?: return lastHit
        return Spatial.intersect(ray,panel,true) ?: lastHit
    }

    /** World point under the cursor on the plane frozen at press time. */
    private fun planar(x: Double, y: Double): Pair<Double, Double>? {
        val ray = (if (direct) Spatial.ray() else ray(x, y)) ?: return null
        val n = Vector3f(axisX).cross(axisY)
        val denom = ray.direction.x*n.x + ray.direction.y*n.y + ray.direction.z*n.z
        if (abs(denom) < 1e-6) return null
        val d = anchor.subtract(ray.origin)
        val t = (d.x*n.x + d.y*n.y + d.z*n.z) / denom
        if (t <= 0) return null
        val p = ray.point(t).subtract(anchor)
        return Pair(p.x*axisX.x + p.y*axisX.y + p.z*axisX.z, p.x*axisY.x + p.y*axisY.y + p.z*axisY.z)
    }

    private fun press(hit: SurfaceHit, ray: Ray) {
        anchor = ray.point(hit.distance)
        val q = Spatial.rotation(panel)
        axisX = Vector3f(1f, 0f, 0f).rotate(q)
        axisY = Vector3f(0f, 1f, 0f).rotate(q)
        startPanel = Vec3(panel.x, panel.y, panel.z)
    }

    fun blocksButton(button: Int) = held != 0 && held != button

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (held != 0 || (!event.isLeftMouse && !event.isRightMouse)) return true
        if (result != 1 || !valid()) return true
        val ray = ray(event.x(),event.y()) ?: return true
        val point = Spatial.pick(event.x()/width, event.y()/height) ?: return true
        if (point.panel !== panel) {
            request(point.panel, false)
            val next = active
            if (next != null && next.panel === point.panel) next.beginPress(point, ray, event, false)
            return true
        }
        return beginPress(point, ray, event, doubleClick)
    }

    internal fun beginPress(point: SurfaceHit, ray: Ray, event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (!valid()) return true
        probeHit = null
        if (event.isLeftMouse && point.region == Region.BUTTON) { button(point.button); return true }
        if (point.region != Region.CONTENT && !event.isLeftMouse) return true
        held = event.button()
        lastHit = point
        when (point.region) {
            Region.TITLE -> { gesture = Gesture.MOVE; press(point, ray) }
            Region.EDGE -> if (event.isLeftMouse) {
                gesture = Gesture.RESIZE
                press(point, ray)
                resizing = point.edges
                lastResize = 0L
                scaleDrag = PanelScale(panel, resizing)
                nativeWorked = false
                startBounds = if (panel.nativeResize) NativeBridge.bounds(panel.slot)
                    ?.takeIf { it[2] > 0 && it[3] > 0 } else null
                startBounds?.let {
                    panel.density = it[2] / panel.width
                    sentSize = doubleArrayOf(it[2], it[3])
                }
            }
            else -> {
                gesture = Gesture.CONTENT
                val button = if (event.isLeftMouse) PanelInput.LEFT else PanelInput.RIGHT
                if (send(button, if (doubleClick) 2 else 1, point)) {
                    panel.raise()
                    if (event.isLeftMouse) contentPressed(point)
                } else { held = 0; gesture = Gesture.NONE }
            }
        }
        return true
    }

    internal fun move(hit: SurfaceHit) = send(PanelInput.MOVE, 0, hit)

    internal fun dragAtCenter(hit: SurfaceHit?) {
        if (gesture == Gesture.CONTENT) {
            if (hit == null || hit.panel !== panel || hit.region != Region.CONTENT) {
                onClose()
                return
            }
            if (hit.u != lastHit?.u || hit.v != lastHit?.v) {
                lastHit = hit
                send(PanelInput.DRAG,0,hit)
            }
        } else if (planar(0.0,0.0) == null) onClose() else dragFrame(0.0,0.0)
    }

    internal fun releaseAtCenter(button: Int, hit: SurfaceHit?) {
        if (held != button) return
        if (gesture == Gesture.CONTENT) {
            val end = hit?.takeIf { it.panel === panel && it.region == Region.CONTENT } ?: lastHit
            if (end != null && !send(PanelInput.UP,0,end)) { onClose(); return }
        } else dragFrame(0.0,0.0,true)
        finishResize()
        held = 0
        lastHit = null
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (held != event.button()) return true
        if (gesture == Gesture.CONTENT) hit(event.x(),event.y())?.let { lastHit = it; send(PanelInput.DRAG,0,it) }
        else dragFrame(event.x(),event.y())
        return true
    }

    private fun dragFrame(x: Double,y: Double, final: Boolean = false) {
        when (gesture) {
            Gesture.MOVE -> planar(x,y)?.let { (ax, ay) ->
                panel.x = startPanel.x + axisX.x*ax + axisY.x*ay
                panel.y = startPanel.y + axisX.y*ax + axisY.y*ay
                panel.z = startPanel.z + axisX.z*ax + axisY.z*ay
            }
            Gesture.RESIZE -> planar(x,y)?.let { (ax, ay) -> resize(ax, ay, final) }
            else -> {}
        }
    }

    /** Drag deltas in blocks → native points at the panel's density. Throttled to ~30 Hz. */
    private fun resize(ax: Double, ay: Double, final: Boolean) {
        val bounds = startBounds
        if (bounds == null) {
            scaleDrag?.apply(ax, ay)
            return
        }
        val ppb = panel.density.takeIf { it > 0 } ?: return
        val e = resizing
        val w = bounds[2] + ppb * when {
            e and Edges.RIGHT != 0 -> ax
            e and Edges.LEFT != 0 -> -ax
            else -> 0.0
        }
        val h = bounds[3] + ppb * when {
            e and Edges.BOTTOM != 0 -> -ay
            e and Edges.TOP != 0 -> ay
            else -> 0.0
        }
        val now = System.nanoTime()
        if (!final && now - lastResize < 33_000_000) return
        if (abs(w - sentSize[0]) < 2 && abs(h - sentSize[1]) < 2) return
        lastResize = now
        sentSize = doubleArrayOf(w, h)
        val code = NativeBridge.manage(panel.slot, WindowOp.RESIZE.code, w, h, e and (Edges.LEFT or Edges.TOP))
        when {
            code == 1 -> { nativeWorked = true; panel.syncNative(e) }
            code == -2 -> Placement.hint("Allow macOS Accessibility access to resize windows")
            // A window that already resized in this gesture failed transiently (mid-animation):
            // keep resizing natively. Only apps that never accept a size scale in the world.
            nativeWorked -> { sentSize = doubleArrayOf(0.0, 0.0); lastResize = 0L }
            else -> {
                startBounds = null
                scaleDrag?.apply(ax, ay)
            }
        }
    }

    private fun finishResize() {
        if (gesture == Gesture.RESIZE && startBounds != null) panel.syncNative(resizing)
        scaleDrag = null
        startBounds = null
        if (gesture == Gesture.MOVE || gesture == Gesture.RESIZE) Layouts.save()
        gesture = Gesture.NONE
        resizing = 0
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (held == event.button()) {
            if (gesture == Gesture.CONTENT) hit(event.x(),event.y())?.let { send(PanelInput.UP,0,it) }
            if (gesture == Gesture.RESIZE) planar(event.x(), event.y())?.let { (ax, ay) -> resize(ax, ay, true) }
            finishResize()
            held = 0
            lastHit = null
        }
        return true
    }

    override fun mouseMoved(x: Double, y: Double) {
        if (held != 0) return
        val point = Spatial.pick(x/width, y/height)?.takeIf { it.panel === panel }
        hover = point
        val now = System.nanoTime()
        if (point?.region == Region.CONTENT && now - lastMove > 16_000_000) {
            lastMove = now
            send(PanelInput.MOVE, 0, point)
        }
    }

    private fun button(index: Int) {
        when (index) {
            0 -> when (panel.kind) {
                SourceKind.WINDOW -> {
                    onClose()
                    val code = NativeBridge.manage(panel.slot, WindowOp.CLOSE.code, 0.0, 0.0, 0)
                    Placement.hint(if (code == 1) "Closing window" else "This window cannot be closed from Unicraft")
                }
                else -> { onClose(); panel.detach(); Layouts.save() }
            }
            1 -> { onClose(); Dock.minimize(panel) }
            2 -> when (panel.kind) {
                SourceKind.WINDOW -> Dock.toggleZoom(panel)
                SourceKind.DISPLAY -> { onClose(); DesktopMode.enter(panel) }
                SourceKind.VM -> { onClose(); DesktopMode.enter(panel) }
            }
        }
    }

    override fun mouseScrolled(x: Double, y: Double, scrollX: Double, scrollY: Double): Boolean {
        if (held == 0) hit(x,y)?.takeIf { it.region == Region.CONTENT }?.let {
            wheel(it,scrollX,scrollY)
        }
        return true
    }

    internal fun wheel(point: SurfaceHit, scrollX: Double, scrollY: Double) {
        fun units(delta: Double) = (100*delta).roundToInt().coerceIn(-32767,32767) and 65535
        send(PanelInput.SCROLL,units(scrollX) shl 16 or units(scrollY),point)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (!keyboardCaptured || !valid()) return false
        val key = event.key()
        if (event.isEscape && event.hasShiftDown()) {
            send(PanelInput.KEY, 41)
            return true
        }
        if (event.isEscape || Keys.isControl(event)) {
            if (!event.repeat()) onClose()
            return true
        }
        val mods = captureKeys.modifiers(event, true) ?: return true
        Vms.keyboard(panel)?.let {
            if (!it.key(event.key(), event.keycode(), mods, true, event.repeat())) onClose()
            return true
        }
        shortcut = mods and 0xcc0 != 0
        if (PanelInput.forwards(key, mods, shortcut)) send(PanelInput.KEY,(mods shl 16) or key)
        return true
    }

    override fun keyReleased(event: KeyEvent): Boolean {
        if (!keyboardCaptured || !valid()) return false
        val mods = captureKeys.modifiers(event, false) ?: return true
        Vms.keyboard(panel)?.let {
            if (!it.key(event.key(), event.keycode(), mods, false, false)) onClose()
        }
        shortcut = mods and 0xcc0 != 0
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (!keyboardCaptured || !valid()) return false
        Vms.keyboard(panel)?.let {
            if (!it.text(event.codepoint())) onClose()
            return true
        }
        if (!shortcut && event.codepoint() >= 32 && !Character.isISOControl(event.codepoint())) send(PanelInput.TEXT,event.codepoint())
        return true
    }
}
