package com.orinel.unicraft.client

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.input.KeyEvent
import net.minecraft.resources.Identifier

/**
 * Rebindable in Controls → Unicraft. Bindings marked "Ctrl" fire only with Control held so
 * plain keys keep their Minecraft meaning.
 */
object Keys {
    private val category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("unicraft", "unicraft"))
    lateinit var manage: KeyMapping
    lateinit var control: KeyMapping
    lateinit var realign: KeyMapping
    lateinit var dock: KeyMapping
    lateinit var desktop: KeyMapping
    lateinit var exit: KeyMapping

    private fun key(name: String, code: Int) =
        KeyMappingHelper.registerKeyMapping(KeyMapping("key.unicraft.$name", code, category))

    fun register() {
        manage = key("manage", InputConstants.KEY_U)
        control = key("control", InputConstants.KEY_I)
        realign = key("realign", InputConstants.KEY_O)
        dock = key("dock", InputConstants.KEY_J)
        desktop = key("desktop", InputConstants.KEY_D)
        exit = key("exit_desktop", InputConstants.KEY_BACKSPACE)
    }

    private fun ctrl(mapping: KeyMapping, event: KeyEvent) = event.hasControlDown() && mapping.matches(event)
    fun isControl(event: KeyEvent) = ctrl(control, event)
    fun isRealign(event: KeyEvent) = ctrl(realign, event)
    fun isDesktop(event: KeyEvent) = ctrl(desktop, event)
    fun isExit(event: KeyEvent) = ready && ctrl(exit, event)
    fun isDock(event: KeyEvent) = !event.hasControlDown() && dock.matches(event)

    fun label(mapping: KeyMapping, withCtrl: Boolean = true) =
        (if (withCtrl) "Ctrl+" else "") + mapping.translatedKeyMessage.string

    /** World-level shortcuts while no screen is open. Returns true when consumed. */
    /** False off macOS, where the client features (and these bindings) are not set up. */
    val ready get() = ::exit.isInitialized

    fun handle(event: KeyEvent, repeat: Boolean): Boolean {
        if (!ready) return false
        val mc = Minecraft.getInstance()
        if (mc.gui.screen() != null || mc.level == null || !mc.isWindowActive) return false
        if (repeat) return isControl(event) || isRealign(event) || isDesktop(event) || isDock(event)
        when {
            isControl(event) -> {
                if (Placement.panel != null) return true
                val hit = Spatial.pick()
                if (hit != null) InteractionScreen.request(hit.panel)
                else Placement.hint("Aim at a live window")
            }
            isRealign(event) -> {
                val panel = Spatial.pick()?.panel ?: Desktop.panels.maxByOrNull { it.order }
                val player = mc.player
                if (panel == null || panel.monitor != null || player == null) Placement.hint("Aim at a window to face it toward you")
                else { panel.face(player.eyePosition); Layouts.save(); Placement.hint("Facing you") }
            }
            isDesktop(event) -> DesktopMode.toggle(Spatial.pick()?.panel)
            isDock(event) -> mc.gui.setScreen(DockScreen())
            else -> return false
        }
        return true
    }
}
