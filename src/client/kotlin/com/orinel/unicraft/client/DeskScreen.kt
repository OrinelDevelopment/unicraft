package com.orinel.unicraft.client

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.network.chat.Component
import java.util.Locale

internal fun text(value: String) = Component.literal(value)

class DeskScreen(private var selected: Panel? = null) : Screen(text("Unicraft")) {
    private enum class View { DESK, PICK, POSITION, CAPTURE }
    private var view = View.DESK
    private var page = 0
    private var rows: List<Source>? = null
    private var note = ""
    private var waiting = false
    private var step = 0.25
    private val ox get() = (width - 300) / 2
    private val oy get() = (height - 216) / 2
    private val panels get() = Desktop.panels

    override fun isPauseScreen() = false

    private fun button(x: Int, y: Int, w: Int, label: String, enabled: Boolean = true, h: Int = 20, action: () -> Unit) {
        val caption = if (font.width(label) <= w-9) label else font.plainSubstrByWidth(label,w-18) + "…"
        addRenderableWidget(Button.builder(text(caption)) { action() }
            .bounds(ox+x, oy+y, w, h).build()).apply {
                active = enabled
                if (caption != label) setTooltip(Tooltip.create(text(label)))
            }
    }

    private fun show(next: View) {
        view = next
        note = ""
        waiting = false
        rows = null
        if (view == View.PICK) {
            page = 0
            waiting = true
            NativeBridge.refresh()
        }
        rebuildWidgets()
    }

    override fun onClose() {
        if (view != View.DESK && minecraft.level != null && selected?.let { it in panels } != false)
            show(View.DESK)
        else super.onClose()
    }

    override fun tick() {
        if (minecraft.level == null || selected?.let { it !in panels } == true) {
            onClose()
            return
        }
        if (!waiting) return
        val data = NativeBridge.listSources()?.decodeToString() ?: "error"
        if (data.isEmpty()) return
        waiting = false
        rows = runCatching {
            Desktop.json.fromJson(data, Array<Source>::class.java).sortedBy { it.app.lowercase() }
        }.getOrNull()
        if (rows == null) note = "Check Screen Recording access, then refresh"
        else if (rows!!.isEmpty()) note = "No shareable windows found"
        rebuildWidgets()
    }

    override fun init() {
        when (view) {
            View.DESK -> desk()
            View.PICK -> picker()
            View.POSITION -> position(selected!!)
            View.CAPTURE -> settings(selected!!)
        }
        button(204,190,88,if (view == View.DESK) "Done" else "Back") {
            if (view == View.DESK) onClose() else show(View.DESK)
        }
    }

    private fun desk() {
        if (selected == null) selected = panels.firstOrNull()
        panels.forEachIndexed { index, p ->
            val prefix = if (selected === p) "> " else ""
            button(8,36+index*19,154,"$prefix${index+1}   ${p.source?.label ?: "Saved position"}", h = 18) {
                selected = p
                note = ""
                rebuildWidgets()
            }
        }
        button(8,190,154,"+  Add window",panels.size < 6) {
            selected = null
            show(View.PICK)
        }
        val p = selected ?: return
        button(172,38,120,if (p.source == null) "Connect" else "Change window") { show(View.PICK) }
        button(172,61,120,"Position & size") { show(View.POSITION) }
        button(172,84,120,"Capture quality") { show(View.CAPTURE) }
        button(172,107,120,"Interact",p.source != null) { interact(p) }
        button(172,130,120,"Disconnect",p.source != null) { p.detach(); rebuildWidgets() }
        button(8,153,154,"Arrange in world",p.source != null) { minecraft.gui.setScreen(ArrangeScreen(p)) }
        button(172,153,120,"Remove panel") {
            p.detach()
            panels.remove(p)
            selected = null
            Layouts.save()
            rebuildWidgets()
        }
    }

    private fun interact(p: Panel) {
        val source = p.source ?: return
        if (!p.texture.ready || NativeBridge.status(p.slot) != 1) {
            note = "Waiting for a frame"
            return
        }
        val consent = ConfirmScreen({ yes ->
            if (yes && p in panels && p.source === source) minecraft.gui.setScreen(InteractionScreen(p))
            else minecraft.gui.setScreen(DeskScreen(p))
        }, text("Allow input for this session?"),
            text("Clicks and typed text will go to ${source.label.take(90)} (#${source.id}). " +
                "Requires macOS Accessibility access. Esc or leaving the game window ends control."),
            text("Allow once"), text("Cancel"))
        minecraft.gui.setScreen(consent)
        consent.setDelay(10)
    }

    private fun picker() {
        val list = rows.orEmpty()
        list.drop(page*6).take(6).forEachIndexed { i, source ->
            button(8,38+i*23,284,"#${source.id}    ${source.width} × ${source.height}    ${source.label}") {
                val p = selected ?: Panel((0..5).first { slot -> panels.none { it.slot == slot } })
                    .apply { placeNew(minecraft.player ?: return@button) }
                if (!p.attach(source)) { note = "Window unavailable. Refresh to try again."; return@button }
                if (p !in panels) panels.add(p)
                selected = p
                Layouts.save()
                show(View.DESK)
            }
        }
        button(8,190,38,"<",page>0) { page--; rebuildWidgets() }
        button(50,190,38,">",(page+1)*6 < list.size) { page++; rebuildWidgets() }
        button(92,190,92,"Refresh",!waiting) { show(View.PICK) }
    }

    private fun position(p: Panel) {
        fun row(i: Int, label: String, value: Number, change: (Int) -> Unit) {
            val top = 38+i*23
            button(8,top,44,"-") { change(-1); Layouts.save(); rebuildWidgets() }
            button(56,top,188,"%s   %.2f".format(Locale.ROOT,label,value.toDouble()),false) {}
            button(248,top,44,"+") { change(1); Layouts.save(); rebuildWidgets() }
        }
        row(0,"X",p.x) { p.x += it*step }
        row(1,"Y",p.y) { p.y += it*step }
        row(2,"Z",p.z) { p.z += it*step }
        row(3,"Turn",p.yaw) { p.yaw = (p.yaw+it*5f)%360f }
        row(4,"Tilt",p.pitch) { p.pitch = (p.pitch+it*5f).coerceIn(-90f,90f) }
        row(5,"Width",p.width) { p.width = (p.width+it*step.toFloat()).coerceIn(0.25f,16f) }
        button(8,190,90,"Bring here") { minecraft.player?.let(p::place); Layouts.save(); rebuildWidgets() }
        button(102,190,94,"Step  $step") {
            step = when(step) { 0.25 -> 1.0; 1.0 -> 0.05; else -> 0.25 }
            rebuildWidgets()
        }
    }

    private fun settings(p: Panel) {
        fun apply() {
            if (p.source?.let(p::attach) == false) { p.detach(); note = "Reconnect to apply these settings" }
            Layouts.save()
            rebuildWidgets()
        }
        button(8,60,284,"Longest edge    ${p.limit} px") {
            p.limit = Desktop.limits[(Desktop.limits.indexOf(p.limit)+1)%Desktop.limits.size]
            apply()
        }
        button(8,96,284,"Frame limit    ${p.fps} fps") {
            p.fps = Desktop.rates[(Desktop.rates.indexOf(p.fps)+1)%Desktop.rates.size]
            apply()
        }
    }

    override fun extractRenderState(g: GuiGraphicsExtractor) {
        val x = ox
        val y = oy
        g.fill(x,y,x+300,y+216,0xf2111924.toInt())
        g.fill(x,y,x+300,y+2,0xff63e3cc.toInt())
        val label = when(view) {
            View.DESK -> "Windows   ${panels.size} / 6"
            View.POSITION -> "Position & size"
            View.PICK -> "Choose a window   ${page+1} / ${maxOf(1,(rows.orEmpty().size+5)/6)}"
            View.CAPTURE -> "Capture quality"
        }
        g.text(font,"UNICRAFT",x+10,y+13,0xff63e3cc.toInt())
        g.text(font,label,x+85,y+13,-1)
        g.fill(x+8,y+30,x+292,y+31,0xff364656.toInt())
        if (view == View.DESK && panels.isEmpty()) {
            g.centeredText(font,"Place your first macOS window",width/2,y+86,-1)
            g.centeredText(font,"New panels appear three blocks ahead.",width/2,y+104,0xffacbfce.toInt())
        }
        if (view == View.CAPTURE) {
            g.centeredText(font,"Lower limits reduce GPU and capture load.",width/2,y+140,-1)
            g.centeredText(font,"Changes apply to this panel only.",width/2,y+154,-1)
        }
        val status = when {
            note.isNotEmpty() -> note
            waiting -> "Looking for macOS windows..."
            Layouts.warning.isNotEmpty() -> Layouts.warning
            view == View.PICK -> "Only the selected window will be captured."
            selected?.source == null -> "Layouts save locally. Connect to start sharing."
            else -> when (NativeBridge.status(selected!!.slot)) {
                1 -> "Live   /   ${selected!!.limit} px max   /   ${selected!!.fps} fps max"
                0 -> "Waiting for a frame. Make the window visible."
                else -> "Capture stopped. Choose a window to reconnect."
            }
        }
        g.text(font,font.plainSubstrByWidth(status,284),x+9,y+177,0xffacd6d7.toInt())
        super.extractRenderState(g)
    }
}
