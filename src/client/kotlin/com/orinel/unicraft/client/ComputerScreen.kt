package com.orinel.unicraft.client

import com.orinel.unicraft.hardware.MonitorEntity
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.BlockPos

/**
 * The in-game computer: power, linked monitors, each monitor's source (window, display or
 * VM) and screen size. Configuration lives in the block entities and persists with the world.
 */
class ComputerScreen(private val pos: BlockPos, private val focus: BlockPos? = null) : Screen(text("Unicraft Computer")) {
    private val w = 340
    private val h = 220
    private val ox get() = (width - w) / 2
    private val oy get() = (height - h) / 2
    private var note = ""
    /** Monitor whose source is being chosen, or null for the overview. */
    private var picking: BlockPos? = null
    private var filter = SourceKind.WINDOW
    private var page = 0

    override fun isPauseScreen() = false

    private fun computer() = MonitorPanels.computer(pos)

    override fun added() { SourceCatalog.request(0) }

    private var signature = 0

    /** Block entity updates arrive asynchronously from the server; rebuild when they change. */
    private fun state() = listOf(computer()?.powered, SourceCatalog.latest.size,
        MonitorPanels.monitors.map { listOf(it.blockPos, it.computer, it.kind, it.key, it.size) }).hashCode()

    override fun tick() {
        SourceCatalog.tick()
        if (computer() == null) { onClose(); return }
        val now = state()
        if (now != signature) { signature = now; rebuildWidgets() }
    }

    private fun button(x: Int, y: Int, bw: Int, label: String, enabled: Boolean = true, tip: String? = null, action: () -> Unit) {
        val caption = if (font.width(label) <= bw - 8) label else font.plainSubstrByWidth(label, bw - 14) + "…"
        addRenderableWidget(Button.builder(text(caption)) { action(); rebuildWidgets() }.bounds(ox + x, oy + y, bw, 18).build()).apply {
            active = enabled
            (tip ?: label.takeIf { caption != label })?.let { setTooltip(Tooltip.create(text(it))) }
        }
    }

    private fun push(m: MonitorEntity, kind: String = m.kind, key: String = m.key, size: Int = m.size, link: BlockPos? = pos) =
        MonitorPanels.send(m.blockPos, link, kind, key, size)

    override fun init() {
        val c = computer() ?: return
        picking?.let { target -> MonitorPanels.monitors.firstOrNull { it.blockPos == target }?.let { picker(it); return } }
        button(w - 104, 6, 96, if (c.powered) "● Power on" else "○ Power off") {
            MonitorPanels.send(pos, null, powered = !c.powered, name = c.name)
        }
        val linked = MonitorPanels.linked(pos).sortedBy { if (it.blockPos == focus) -1 else it.blockPos.asLong().toInt() }
        linked.take(7).forEachIndexed { i, m ->
            val y = 32 + i * 22
            val label = if (m.kind.isEmpty()) "Choose source…" else SourceRef(m.kind, m.key).label
            button(118, y, 132, label, tip = "Window, display or running virtual machine") {
                picking = m.blockPos
                page = 0
                SourceCatalog.request(0)
            }
            button(254, y, 40, "${m.size}×", tip = "Screen width in blocks") { push(m, size = m.size % 4 + 1) }
            button(298, y, 34, "✕", tip = "Unlink this monitor") { push(m, link = null) }
        }
        val free = MonitorPanels.monitors.filter { it.computer == null && !it.isRemoved && it.blockPos.distSqr(pos) <= 256 }
        button(8, h - 26, 150, "Link ${free.size} nearby monitor${if (free.size == 1) "" else "s"}", free.isNotEmpty()) {
            free.forEach { push(it) }
            note = "Linked ${free.size}"
        }
        button(162, h - 26, 70, "Refresh") { SourceCatalog.request(0); note = "Looking for sources…" }
        button(w - 74, h - 26, 66, "Done") { onClose() }
    }

    private fun picker(m: MonitorEntity) {
        listOf(SourceKind.WINDOW, SourceKind.DISPLAY, SourceKind.VM).forEachIndexed { i, k ->
            button(8 + i * 80, 30, 76, k.label + "s", filter != k) { filter = k; page = 0 }
        }
        val list = SourceCatalog.latest.filter { it.type == filter }
            .sortedWith(compareBy({ it.app.lowercase() }, { it.title.lowercase() }))
        list.drop(page * 6).take(6).forEachIndexed { i, source ->
            button(8, 52 + i * 22, w - 16, source.label) {
                val ref = source.ref()
                push(m, ref.kind, ref.key)
                picking = null
                note = "Monitor shows ${ref.label}"
            }
        }
        button(8, h - 26, 38, "<", page > 0) { page-- }
        button(50, h - 26, 38, ">", (page + 1) * 6 < list.size) { page++ }
        button(92, h - 26, 70, "None") { push(m, "", ""); picking = null }
        button(166, h - 26, 70, "Refresh") { SourceCatalog.request(0) }
        button(w - 74, h - 26, 66, "Back") { picking = null }
    }

    override fun extractRenderState(g: GuiGraphicsExtractor) {
        val x = ox
        val y = oy
        val c = computer()
        g.fill(x, y, x + w, y + h, 0xf20f1620.toInt())
        g.fill(x, y, x + w, y + 2, 0xff63e3cc.toInt())
        g.text(font, "COMPUTER", x + 10, y + 11, 0xff63e3cc.toInt())
        g.text(font, c?.name ?: "", x + 70, y + 11, -1)
        g.fill(x + 8, y + 27, x + w - 8, y + 28, 0xff2a3746.toInt())
        val linked = if (picking != null) emptyList() else
            MonitorPanels.linked(pos).sortedBy { if (it.blockPos == focus) -1 else it.blockPos.asLong().toInt() }
        linked.take(7).forEachIndexed { i, m ->
            val panel = Desktop.monitors[m.blockPos]
            val state = when {
                c?.powered != true -> "off"
                panel?.live == true -> "live"
                m.kind.isEmpty() -> "idle"
                else -> "waiting"
            }
            val color = when (state) { "live" -> 0xff3ccf7a; "waiting" -> 0xffe5b33a; else -> 0xff6b7280 }.toInt()
            val p = m.blockPos
            g.fill(x + 10, y + 38 + i * 22, x + 14, y + 42 + i * 22, color)
            g.text(font, "${p.x}, ${p.y}, ${p.z}" + if (p == focus) "  ◂" else "", x + 20, y + 37 + i * 22, -1)
        }
        if (linked.isEmpty() && picking == null) g.centeredText(font, "No monitors linked. Place monitors nearby and link them.", x + w / 2, y + 90, 0xffacbfce.toInt())
        val status = note.ifEmpty {
            if (c?.powered == true) "Powered on: linked monitors show their sources on your Mac only."
            else "Power on to start the monitors' captures."
        }
        g.text(font, font.plainSubstrByWidth(status, w - 18), x + 9, y + h - 40, 0xffacd6d7.toInt())
        super.extractRenderState(g)
    }
}
