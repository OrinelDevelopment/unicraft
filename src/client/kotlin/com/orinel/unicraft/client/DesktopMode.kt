package com.orinel.unicraft.client

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import org.slf4j.LoggerFactory
import kotlin.math.roundToInt

/**
 * Desktop takeover: the selected display (or VM) fills the Minecraft window, the world and HUD
 * are hidden, and input goes to macOS. Minecraft keeps OS focus throughout, so exit is always
 * reachable: the configured exit binding (checked before any screen), holding Escape for 1.5 s,
 * losing focus, or the source stopping.
 */
object DesktopMode {
    private val log = LoggerFactory.getLogger("unicraft")
    var panel: Panel? = null
        private set
    @JvmStatic val active get() = panel != null && Minecraft.getInstance().gui.screen() is DesktopScreen

    fun toggle(aimed: Panel?) {
        if (panel != null) { exit(); return }
        val target = aimed?.takeIf { it.kind != SourceKind.WINDOW && it.live }
            ?: Desktop.all.filter { it.kind == SourceKind.DISPLAY && it.live }.maxByOrNull { it.order }
            ?: Desktop.all.filter { it.kind == SourceKind.VM && it.live }.maxByOrNull { it.order }
        if (target == null) {
            Placement.hint("Connect a display in the manager first")
            return
        }
        enter(target)
    }

    fun enter(target: Panel) {
        val mc = Minecraft.getInstance()
        if (!target.live) { Placement.hint("Waiting for a live frame"); return }
        if (target.kind == SourceKind.VM) { open(target); return }
        val consent = ConfirmScreen({ yes ->
            if (yes && target.live) open(target) else mc.gui.setScreen(null)
        }, text("Enter desktop mode?"),
            text("Minecraft is hidden and your clicks, scrolling and typing go to the macOS windows of " +
                "${target.source?.label?.take(60)}. Exit any time with ${Keys.label(Keys.exit)} " +
                "or by holding Esc. Requires Accessibility access."),
            text("Enter desktop"), text("Cancel"))
        mc.gui.setScreen(consent)
        consent.setDelay(10)
    }

    private fun open(target: Panel) {
        panel = target
        target.raise()
        Minecraft.getInstance().gui.setScreen(DesktopScreen(target))
        log.info("Desktop mode entered ({})", target.kind)
    }

    fun exit(closing: Boolean = false) {
        val current = panel ?: return
        panel = null
        val mc = Minecraft.getInstance()
        if (!closing && mc.gui.screen() is DesktopScreen) mc.gui.setScreen(null)
        log.info("Desktop mode exited")
        if (current.source != null) Placement.hint("Back in Minecraft")
    }

    /**
     * Called from the keyboard mixin before Minecraft or any screen sees the key, so no screen
     * state can swallow the exit binding.
     */
    @JvmStatic fun preKey(event: KeyEvent, action: Int): Boolean {
        if (panel == null || action == 0) return false
        if (Keys.isExit(event)) { exit(); return true }
        return false
    }
}

class DesktopScreen(private val panel: Panel) : Screen(text("macOS desktop")) {
    private var session = 0
    private var held = 0
    private var shortcut = false
    private var escapeSince = 0L
    private var escapeHeld = 0L
    private var lastMove = 0L
    private var box = IntArray(4)

    override fun isPauseScreen() = false
    override fun shouldCloseOnEsc() = false
    override fun isInputCaptured() = session == 1
    override fun extractBackground(graphics: GuiGraphicsExtractor) {}

    override fun added() {
        session = PanelInput.send(panel, PanelInput.BEGIN)
        LoggerFactory.getLogger("unicraft").info("Desktop input session {}", session)
        if (session == 1) minecraft.textInputManager().startTextInput(this)
        else if (session == -2) Placement.hint("Allow macOS Accessibility access for desktop control")
    }

    override fun removed() {
        PanelInput.send(panel, PanelInput.END)
        minecraft.textInputManager().stopTextInput(this)
        session = -1
        held = 0
        DesktopMode.exit(closing = true)
    }

    override fun tick() {
        // Physical key state, independent of event delivery: holding Escape always exits.
        if (com.mojang.blaze3d.platform.InputConstants.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_ESCAPE)) {
            if (escapeHeld == 0L) escapeHeld = System.nanoTime()
            else if (System.nanoTime() - escapeHeld > 1_500_000_000L) { DesktopMode.exit(); return }
        } else escapeHeld = 0L
        val ok = minecraft.isWindowActive && panel.source != null && NativeBridge.status(panel.slot) >= 0 &&
            panel in Desktop.all && session == 1
        if (!ok) DesktopMode.exit()
    }

    private fun map(x: Double, y: Double): Pair<Double, Double>? {
        val (x0, y0, w, h) = box.toList()
        if (w <= 0 || h <= 0) return null
        val u = (x - x0) / w
        val v = (y - y0) / h
        return if (held == 0 && (u !in 0.0..1.0 || v !in 0.0..1.0)) null
            else Pair(u.coerceIn(0.0, 0.999999), v.coerceIn(0.0, 0.999999))
    }

    private fun send(kind: Int, key: Int, at: Pair<Double, Double>? = null) {
        if (session != 1) return
        val code = PanelInput.send(panel, kind, at?.first ?: 0.0, at?.second ?: 0.0, key)
        if (code < 0) { session = code; DesktopMode.exit() }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (held != 0 || (!event.isLeftMouse && !event.isRightMouse)) return true
        val at = map(event.x(), event.y()) ?: return true
        held = event.button()
        send(if (event.isLeftMouse) PanelInput.LEFT else PanelInput.RIGHT, if (doubleClick) 2 else 1, at)
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (held == event.button()) map(event.x(), event.y())?.let { send(PanelInput.DRAG, 0, it) }
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (held == event.button()) {
            map(event.x(), event.y())?.let { send(PanelInput.UP, 0, it) }
            held = 0
        }
        return true
    }

    override fun mouseMoved(x: Double, y: Double) {
        val now = System.nanoTime()
        if (held != 0 || now - lastMove < 16_000_000) return
        lastMove = now
        map(x, y)?.let { send(PanelInput.MOVE, 0, it) }
    }

    override fun mouseScrolled(x: Double, y: Double, scrollX: Double, scrollY: Double): Boolean {
        if (held == 0) map(x, y)?.let {
            fun units(delta: Double) = (100*delta).roundToInt().coerceIn(-32767,32767) and 65535
            send(PanelInput.SCROLL, units(scrollX) shl 16 or units(scrollY), it)
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (Keys.isExit(event)) { DesktopMode.exit(); return true }
        if (event.isEscape) {
            // Holding Escape always exits; a tap is forwarded to macOS.
            val now = System.nanoTime()
            if (!event.repeat()) escapeSince = now
            else if (escapeSince != 0L && now - escapeSince > 1_500_000_000L) { DesktopMode.exit(); return true }
            if (!event.repeat()) send(PanelInput.KEY, 41)
            return true
        }
        val mods = PanelInput.modifiers(event)
        Vms.keyboard(panel)?.let {
            if (!it.key(event.key(), event.keycode(), mods, true, event.repeat())) onClose()
            return true
        }
        shortcut = mods and 0xcc0 != 0
        if (PanelInput.forwards(event.key(), mods, shortcut)) send(PanelInput.KEY, (mods shl 16) or event.key())
        return true
    }

    override fun keyReleased(event: KeyEvent): Boolean {
        if (event.isEscape) escapeSince = 0L
        Vms.keyboard(panel)?.let {
            if (!it.key(event.key(), event.keycode(), PanelInput.modifiers(event), false, false)) onClose()
        }
        shortcut = false
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        Vms.keyboard(panel)?.let {
            if (!it.text(event.codepoint())) onClose()
            return true
        }
        if (!shortcut && event.codepoint() >= 32 && !Character.isISOControl(event.codepoint())) send(PanelInput.TEXT, event.codepoint())
        return true
    }

    override fun extractRenderState(g: GuiGraphicsExtractor) {
        // The level is not rendered in desktop mode, so frames are pulled here.
        panel.texture.update()
        g.fill(0, 0, width, height, 0xff000000.toInt())
        if (!panel.texture.ready) {
            g.centeredText(font, "Waiting for the desktop…", width / 2, height / 2, -1)
            return
        }
        val aspect = panel.texture.aspect
        val w = minOf(width.toDouble(), height * aspect.toDouble())
        val h = w / aspect
        val x0 = ((width - w) / 2).toInt()
        val y0 = ((height - h) / 2).toInt()
        box = intArrayOf(x0, y0, w.toInt(), h.toInt())
        g.blit(panel.texture.id, x0, y0, x0 + w.toInt(), y0 + h.toInt(), 0f, 1f, 0f, 1f)
        if (session != 1) g.centeredText(font, "Input unavailable. Exit with ${Keys.label(Keys.exit)}.", width / 2, 6, 0xffe5b33a.toInt())
    }
}
