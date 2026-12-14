package com.orinel.unicraft.client

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import kotlin.math.atan2
import kotlin.math.sqrt

/** Window-state actions shared by title buttons, the dock and the manager. */
object Dock {
    private val zoomed = mutableSetOf<Panel>()

    fun minimize(panel: Panel) {
        panel.hotbar = null
        panel.minimized = true
        if (panel.kind.manageable) NativeBridge.manage(panel.slot, WindowOp.MINIMIZE.code, 0.0, 0.0, 0)
        Layouts.save()
        Placement.hint("Minimized. Press ${Keys.label(Keys.dock, false)} for the dock.")
    }

    fun restore(panel: Panel) {
        panel.hotbar = null
        panel.minimized = false
        if (panel.kind.manageable) NativeBridge.manage(panel.slot, WindowOp.RESTORE.code, 0.0, 0.0, 0)
        panel.raise()
        Layouts.save()
    }

    fun toggleZoom(panel: Panel) {
        if (!panel.kind.manageable) return
        val op = if (panel in zoomed) WindowOp.RESTORE else WindowOp.MAXIMIZE
        val code = NativeBridge.manage(panel.slot, op.code, 0.0, 0.0, 0)
        if (code == 1) { if (op == WindowOp.MAXIMIZE) zoomed += panel else zoomed -= panel }
        else if (code == -2) Placement.hint("Allow macOS Accessibility access to manage windows")
    }

    /** Turn the player to look at a panel. */
    fun look(panel: Panel) {
        val player = net.minecraft.client.Minecraft.getInstance().player ?: return
        val eye = player.eyePosition
        val target = Spatial.origin(panel)
        val d = target.subtract(eye)
        player.setYRot(Math.toDegrees(atan2(-d.x, d.z)).toFloat())
        player.setXRot(-Math.toDegrees(atan2(d.y, sqrt(d.x*d.x + d.z*d.z))).toFloat())
    }

    fun bringHere(panel: Panel) {
        if (panel.monitor != null) return
        net.minecraft.client.Minecraft.getInstance().player?.let(panel::place)
        panel.hotbar = null
        panel.minimized = false
        panel.raise()
        Layouts.save()
    }
}

/**
 * The spatial dock: live thumbnails of every connected source. Click to focus (the camera
 * turns toward it), restore minimized panels, bring them here or disconnect.
 */
class DockScreen : Screen(text("Unicraft dock")) {
    private val tiles get() = Desktop.all.filter { it.source != null || it.ref != null }
    private var tile = 96
    private val top get() = height - tile * 10 / 16 - 52

    override fun isPauseScreen() = false
    override fun extractBackground(graphics: GuiGraphicsExtractor) {}

    override fun init() {
        val list = tiles
        tile = if (list.isEmpty()) 96 else ((width - 24) / list.size - 6).coerceIn(48, 110)
        val total = list.size * (tile + 6) - 6
        var x = (width - total) / 2
        for (panel in list) {
            val label = panel.source?.label ?: panel.ref?.heading ?: "Saved position"
            val main = addRenderableWidget(FlatButton(x, top, tile, tile * 10 / 16, text(""), {
                when {
                    panel.source == null -> minecraft.gui.setScreen(DeskScreen(panel))
                    panel.hotbar != null -> Placement.start(panel, false)
                    panel.minimized -> { Dock.restore(panel); Dock.look(panel); onClose() }
                    else -> { panel.raise(); Dock.look(panel); onClose() }
                }
            }, FlatButton.Style.ROW))
            main.setTooltip(Tooltip.create(text(label)))
            val small = (tile - 4) / 3
            fun mini(i: Int, caption: String, tip: String, enabled: Boolean, action: () -> Unit) {
                addRenderableWidget(FlatButton(x + i * (small + 2), top + tile * 10 / 16 + 3, small, 14, text(caption),
                    { action(); rebuildWidgets() })).apply {
                        active = enabled
                        setTooltip(Tooltip.create(text(tip)))
                    }
            }
            mini(0, if (panel.minimized) "▢" else "–", if (panel.minimized) "Restore" else "Minimize", panel.source != null) {
                if (panel.minimized) Dock.restore(panel) else Dock.minimize(panel)
            }
            mini(1, "⌖", "Bring here", panel.monitor == null) { Dock.bringHere(panel) }
            mini(2, "×", "Disconnect", panel.source != null) { panel.detach(); Layouts.save() }
            x += tile + 6
        }
        val buttons = listOf<Pair<String, () -> Unit>>(
            "Manager" to { minecraft.gui.setScreen(DeskScreen()) },
            "Reconnect all" to { Reconnect.all(); rebuildWidgets() },
            "Desktop mode" to { onClose(); DesktopMode.toggle(null) },
        )
        buttons.forEachIndexed { i, (name, action) ->
            addRenderableWidget(FlatButton(width / 2 - 150 + i * 102, top - 26, 96, 18, text(name), { action() }))
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (Keys.isDock(event)) { onClose(); return true }
        return super.keyPressed(event)
    }

    override fun extractRenderState(g: GuiGraphicsExtractor) {
        val list = tiles
        val total = list.size * (tile + 6) - 6
        val left = (width - maxOf(total, 300)) / 2 - 10
        g.fill(left, top - 34, width - left, height - 8, 0xd8111924.toInt())
        g.fill(left, top - 34, width - left, top - 33, 0xff63e3cc.toInt())
        super.extractRenderState(g)
        var x = (width - total) / 2
        val h = tile * 10 / 16
        for (panel in list) {
            if (panel.texture.ready) {
                val aspect = panel.texture.aspect
                val w = minOf(tile - 6, ((h - 6) * aspect).toInt())
                val th = (w / aspect).toInt()
                val x0 = x + (tile - w) / 2
                val y0 = top + (h - th) / 2
                g.blit(panel.texture.id, x0, y0, x0 + w, y0 + th, 0f, 1f, 0f, 1f)
                if (panel.minimized) g.fill(x0, y0, x0 + w, y0 + th, 0x99111924.toInt())
            } else g.centeredText(font, if (panel.source == null) "offline" else "…", x + tile / 2, top + h / 2 - 4, 0xffacbfce.toInt())
            val dot = when {
                panel.source == null -> 0xff6b7280
                panel.minimized -> 0xffe5b33a
                NativeBridge.status(panel.slot) == 1 -> 0xff3ccf7a
                else -> 0xffe5534b
            }.toInt()
            val icon = panel.source?.icon ?: panel.ref?.icon
            val name = panel.source?.heading ?: panel.ref?.heading ?: ""
            if (icon != null) Icons.draw(g, font, icon, name, x + 3, top + 3, 14)
            g.fill(x + tile - 7, top + 3, x + tile - 3, top + 7, dot)
            x += tile + 6
        }
        if (list.isEmpty()) g.centeredText(font, "No windows yet. Open the manager to add one.", width / 2, top + 20, -1)
        g.centeredText(font, "Click to focus  ·  ${Keys.label(Keys.dock, false)} closes", width / 2, height - 20, 0xffacbfce.toInt())
    }
}

/** Reconnect saved panels by their hint (app name, display name or VM name). */
object Reconnect {
    private var pending = false

    fun all() {
        pending = true
        NativeBridge.refresh()
    }

    fun tick() {
        if (!pending) return
        val data = NativeBridge.listSources()?.decodeToString() ?: return
        if (data.isEmpty()) return
        pending = false
        val rows = runCatching { Desktop.json.fromJson(data, Array<Source>::class.java).toList() }.getOrNull() ?: return
        val sources = Vms.resolve(rows)
        val used = Desktop.all.mapNotNull { it.source?.let { s -> s.kind to s.id } }.toMutableSet()
        var count = 0
        for (panel in Desktop.all.filter { it.source == null && it.ref != null }) {
            if (!Desktop.canStream()) break
            val match = sources.firstOrNull { panel.ref!!.matches(it) && (it.kind to it.id) !in used } ?: continue
            if (panel.attach(match)) { used += match.kind to match.id; count++ }
        }
        Placement.hint(if (count == 0) "Nothing to reconnect" else "Reconnected $count")
        Layouts.save()
    }
}

