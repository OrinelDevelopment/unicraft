package com.orinel.unicraft.client

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.util.Locale

internal fun text(value: String) = Component.literal(value)

/**
 * The Unicraft manager. One layout for every view: a header with tabs, a content area and a
 * status line. Panels on the left, actions for the selection on the right.
 */
class DeskScreen(private var selected: Panel? = null, private var view: View = View.DESK) : Screen(text("Unicraft")) {
    enum class View { DESK, PICK, POSITION, CAPTURE, SETTINGS }
    private var filter = SourceKind.WINDOW
    private var page = 0
    private var rows: List<Source>? = null
    private var note = ""
    private var waiting = false
    private var step = 0.25
    private val w = 340
    private val h = 248
    /** Icon rows: a plain button for input, drawn over with icon, name and dimmed detail. */
    private class Row(val x: Int, val y: Int, val w: Int, val h: Int, val icon: Icons.Key?, val title: String,
                      val detail: String, val dot: (() -> Int)? = null, val selected: Boolean = false)
    private val rowsDrawn = mutableListOf<Row>()

    private fun row(x: Int, y: Int, bw: Int, bh: Int, icon: Icons.Key?, title: String, detail: String,
                    dot: (() -> Int)? = null, selected: Boolean = false, enabled: Boolean = true, action: () -> Unit) {
        val tip = if (detail.isBlank()) title else "$title\n$detail"
        addRenderableWidget(FlatButton(ox + x, oy + y, bw, bh, text(""), { action() },
            if (selected) FlatButton.Style.ROW_SELECTED else FlatButton.Style.ROW)).apply {
            active = enabled
            setTooltip(Tooltip.create(text(tip)))
        }
        rowsDrawn += Row(x, y, bw, bh, icon, title, detail, dot, selected)
    }
    private val ox get() = (width - w) / 2
    private val oy get() = (height - h) / 2
    private val panels get() = Desktop.panels

    override fun isPauseScreen() = false

    private fun button(x: Int, y: Int, bw: Int, label: String, enabled: Boolean = true, bh: Int = 20,
                       tip: String? = null, style: FlatButton.Style = FlatButton.Style.NORMAL, action: () -> Unit) {
        val caption = if (font.width(label) <= bw-9) label else font.plainSubstrByWidth(label,bw-18) + "…"
        addRenderableWidget(FlatButton(ox+x, oy+y, bw, bh, text(caption), { action() }, style)).apply {
                active = enabled
                val hint = tip ?: label.takeIf { caption != label }
                if (hint != null) setTooltip(Tooltip.create(text(hint)))
            }
    }

    private fun show(next: View, kind: SourceKind = filter) {
        view = next
        filter = kind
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
            selected = null
            if (view != View.DESK && view != View.SETTINGS && view != View.PICK) show(View.DESK)
        }
        if (!waiting) return
        val data = NativeBridge.listSources()?.decodeToString() ?: "error"
        if (data.isEmpty()) return
        waiting = false
        rows = runCatching {
            Vms.resolve(Desktop.json.fromJson(data, Array<Source>::class.java).toList())
                .filter { it.type == filter }
                .sortedWith(compareBy({ it.heading.lowercase() }, { it.detail.lowercase() }))
        }.getOrNull()
        if (rows == null) note = "Check Screen Recording access, then refresh"
        else if (rows!!.isEmpty()) note = when (filter) {
            SourceKind.VM -> "No running virtual machines. Start one from a Unicraft Server."
            SourceKind.DISPLAY -> "No displays available"
            SourceKind.WINDOW -> "No shareable windows found"
        }
        rebuildWidgets()
    }

    override fun init() {
        rowsDrawn.clear()
        tabs()
        when (view) {
            View.DESK -> desk()
            View.PICK -> picker()
            View.POSITION -> selected?.let(::position) ?: show(View.DESK)
            View.CAPTURE -> selected?.let(::capture) ?: show(View.DESK)
            View.SETTINGS -> settings()
        }
        button(w-74,h-26,66,if (view == View.DESK) "Done" else "Back", style = FlatButton.Style.PRIMARY) {
            if (view == View.DESK) onClose() else show(View.DESK)
        }
    }

    private fun tabs() {
        val names = listOf("Panels" to View.DESK, "Settings" to View.SETTINGS)
        names.forEachIndexed { i, (name, target) ->
            button(w-150+i*72,6,68,name,view != target,16,
                style = if (view == target) FlatButton.Style.SELECTED else FlatButton.Style.NORMAL) { show(target) }
        }
    }

    private fun desk() {
        if (selected == null) selected = panels.maxByOrNull { it.order }
        val shown = panels.drop(page*9).take(9)
        shown.forEachIndexed { index, p ->
            // Evaluated every frame so the dot follows the live capture state.
            val dot = { when {
                p.source == null -> 0xff6b7280
                p.minimized -> 0xffe5b33a
                NativeBridge.status(p.slot) == 1 -> 0xff3ccf7a
                NativeBridge.status(p.slot) == 0 -> 0xffe5b33a
                else -> 0xffe5534b
            }.toInt() }
            val src = p.source
            row(8, 30 + index * 18, 150, 16, src?.icon ?: p.ref?.icon, src?.heading ?: p.ref?.heading ?: "Saved position",
                src?.detail ?: "offline", dot, selected === p) {
                selected = p
                note = ""
                rebuildWidgets()
            }
        }
        if (panels.size > 9) {
            button(8,194,30,"<",page>0,14) { page--; rebuildWidgets() }
            button(42,194,30,">",(page+1)*9 < panels.size,14) { page++; rebuildWidgets() }
        }
        val room = panels.size < Desktop.SLOTS && Desktop.freeSlot() != null
        button(8,h-26,58,"+ Window",room) { selected = null; show(View.PICK, SourceKind.WINDOW) }
        button(70,h-26,58,"+ Display",room) { selected = null; show(View.PICK, SourceKind.DISPLAY) }
        button(132,h-26,40,"+ VM",room) { selected = null; show(View.PICK, SourceKind.VM) }
        button(176,h-26,44,"Dock") { minecraft.gui.setScreen(DockScreen()) }
        val p = selected ?: return
        val live = p.source != null
        val window = p.kind == SourceKind.WINDOW
        val col1 = 166
        val col2 = 252
        var y = 30
        fun row(a: Pair<String, () -> Unit>?, b: Pair<String, () -> Unit>?, aOn: Boolean = true, bOn: Boolean = true) {
            a?.let { (label, action) -> button(col1,y,83,label,aOn,16) { action() } }
            b?.let { (label, action) -> button(col2,y,80,label,bOn,16) { action() } }
            y += 18
        }
        row(Pair(if (live) "Source…" else "Connect") { show(View.PICK, p.kind) },
            Pair("Control") { InteractionScreen.request(p) }, true, live && !p.minimized && p.hotbar == null)
        row(Pair("Place") { Placement.start(p,false) }, Pair("Adjust") { minecraft.gui.setScreen(ArrangeScreen(p)) }, live, live)
        row(Pair("Position") { show(View.POSITION) }, Pair("Quality") { show(View.CAPTURE) })
        row(Pair(if (p.minimized) "Restore" else "Minimize") {
                if (p.minimized) Dock.restore(p) else Dock.minimize(p); rebuildWidgets() },
            Pair("Face me") { minecraft.player?.eyePosition?.let(p::face); Layouts.save() }, live)
        row(Pair("Maximize") { Dock.toggleZoom(p); note = "Toggled native size" },
            Pair("Close window") {
                val code = NativeBridge.manage(p.slot, WindowOp.CLOSE.code, 0.0, 0.0, 0)
                note = when (code) { 1 -> "Asked the app to close the window"; -2 -> "Allow Accessibility access first"; else -> "This window cannot be closed" }
            }, live && window, live && window)
        row(Pair(if (p.framed) "Frame: on" else "Frame: off") { p.framed = !p.framed; Layouts.save(); rebuildWidgets() },
            Pair("Desktop mode") { onClose(); DesktopMode.enter(p) }, true, live && !window)
        row(Pair("Disconnect") { p.detach(); Layouts.save(); rebuildWidgets() },
            Pair("Remove") {
                p.detach()
                panels.remove(p)
                selected = null
                Layouts.save()
                rebuildWidgets()
            }, live)
    }

    private fun picker() {
        val kinds = listOf(SourceKind.WINDOW, SourceKind.DISPLAY, SourceKind.VM)
        kinds.forEachIndexed { i, k -> button(8+i*80,30,76,k.plural,filter != k,16,
            style = if (filter == k) FlatButton.Style.SELECTED else FlatButton.Style.NORMAL) { show(View.PICK, k) } }
        val list = rows.orEmpty()
        list.drop(page*8).take(8).forEachIndexed { i, source ->
            val previous = list.getOrNull(page*8 + i - 1)
            // Consecutive windows of one app share a heading: later rows show only the title.
            val same = source.type == SourceKind.WINDOW && previous?.type == SourceKind.WINDOW && previous.appName == source.appName && i > 0
            val title = if (same) "" else source.heading
            val detail = source.detail.ifBlank { if (source.type == SourceKind.WINDOW) "${source.width}×${source.height}" else "" }
            row(8, 50 + i * 19, w - 16, 17, if (same) null else source.icon, title, detail,
                enabled = Desktop.canStream() || selected?.source != null) {
                val slot = selected?.slot ?: Desktop.freeSlot() ?: run { note = "All slots are in use"; return@row }
                val p = selected ?: Panel(slot).also {
                    // Displays default to their native resolution limit.
                    if (source.type == SourceKind.DISPLAY) it.limit = Desktop.limits.firstOrNull { l ->
                        l >= source.width * source.scale } ?: Desktop.limits.last()
                }
                if (!p.attach(source)) { note = "Source unavailable. Refresh to try again."; return@row }
                if (p !in panels && p.monitor == null) {
                    panels.add(p)
                    if (source.type == SourceKind.DISPLAY) p.width = 4f
                    Placement.start(p,true)
                    return@row
                }
                selected = p
                Layouts.save()
                show(View.DESK)
            }
        }
        button(8,h-26,38,"<",page>0) { page--; rebuildWidgets() }
        button(50,h-26,38,">",(page+1)*8 < list.size) { page++; rebuildWidgets() }
        button(92,h-26,72,"Refresh",!waiting) { show(View.PICK) }
    }

    private fun position(p: Panel) {
        fun row(i: Int, label: String, value: Number, change: (Int) -> Unit) {
            val top = 32+i*22
            button(8,top,44,"-") { change(-1); Layouts.save(); rebuildWidgets() }
            button(56,top,w-112,"%s   %.2f".format(Locale.ROOT,label,value.toDouble()),false) {}
            button(w-52,top,44,"+") { change(1); Layouts.save(); rebuildWidgets() }
        }
        row(0,"X",p.x) { p.x += it*step }
        row(1,"Y",p.y) { p.y += it*step }
        row(2,"Z",p.z) { p.z += it*step }
        row(3,"Turn",p.yaw) { p.yaw = (p.yaw+it*5f)%360f }
        row(4,"Tilt",p.pitch) { p.pitch = (p.pitch+it*5f)%360f }
        row(5,"Roll",p.roll) { p.roll = (p.roll+it*5f)%360f }
        row(6,"Width",p.width) { p.width = (p.width+it*step.toFloat()).coerceAtLeast(0.001f); p.density = 0.0 }
        button(8,h-26,80,"Bring here") { Dock.bringHere(p); rebuildWidgets() }
        button(92,h-26,70,"Step  $step") {
            step = when(step) { 0.25 -> 1.0; 1.0 -> 0.05; else -> 0.25 }
            rebuildWidgets()
        }
    }

    private fun capture(p: Panel) {
        fun apply() {
            if (p.source?.let(p::attach) == false) { p.detach(); note = "Reconnect to apply these settings" }
            Layouts.save()
            rebuildWidgets()
        }
        val override = when (p.resizeOverride) {
            null -> "Use global default"
            true -> "Native window"
            false -> "Panel only"
        }
        button(8,110,w-16,"Resize   $override", p.kind.resizable) {
            p.resizeOverride = when (p.resizeOverride) { null -> false; false -> true; true -> null }
            Layouts.save()
            rebuildWidgets()
        }
        button(8,50,w-16,"Longest edge    ${p.limit} px") {
            p.limit = Desktop.limits[(Desktop.limits.indexOf(p.limit)+1)%Desktop.limits.size]
            apply()
        }
        button(8,80,w-16,"Frame limit    ${p.fps} fps") {
            p.fps = Desktop.rates[(Desktop.rates.indexOf(p.fps)+1)%Desktop.rates.size]
            apply()
        }
    }

    private fun settings() {
        val s = Settings.current
        fun cycle(values: List<Int>, current: Int) = values[(values.indexOf(current).coerceAtLeast(-1) + 1) % values.size]
        fun line(i: Int, label: String, tip: String, action: () -> Unit) =
            button(8,26+i*18,w-16,label, bh = 17, tip = tip) { action(); Settings.save(); rebuildWidgets() }
        val mode = s.keyboardMode ?: KeyboardMode.SHORTCUT
        val key = Keys.label(Keys.keyboard)
        val label = when (mode) {
            KeyboardMode.SHORTCUT -> key
            KeyboardMode.TEXT_FIELDS -> "Text fields"
            KeyboardMode.CLICK -> "On click"
        }
        line(0,"Keyboard capture   $label",
            "Cycle between $key, detected macOS text fields, and any left-click in content (including VMs). Esc releases input.") {
            s.keyboardMode = mode.next() }
        line(9,"Resize   ${if (s.nativeResize) "Native window" else "Panel only"}",
            "Panel only keeps the aspect ratio. Native window uses macOS Accessibility. Override under Quality.") {
            s.nativeResize = !s.nativeResize }
        line(1,"Simultaneous streams   ${s.streams}","Upper bound for live captures, monitors and VM displays") {
            s.streams = cycle((1..Desktop.SLOTS).toList(), s.streams) }
        line(2,"Maximum frame rate   ${s.maxFps} fps","Caps every stream") { s.maxFps = cycle(listOf(15,30,60,120), s.maxFps) }
        line(3,"Maximum capture edge   ${s.maxEdge} px","Caps every stream's longest edge") {
            s.maxEdge = cycle(listOf(1280,1920,2560,3840,5120,7680), s.maxEdge) }
        line(4,"Adaptive quality   ${if (s.adaptive) "on" else "off"}","Lower resolution and rate for distant or hidden panels") {
            s.adaptive = !s.adaptive }
        line(5,"Window frames by default   ${if (s.frames) "on" else "off"}","3D frame, title bar and resize border") {
            s.frames = !s.frames }
        line(6,"VM CPU limit   ${s.vmCpus} cores","Maximum cores a virtual machine may use") {
            s.vmCpus = cycle((1..Runtime.getRuntime().availableProcessors()).toList(), s.vmCpus) }
        line(7,"VM memory limit   ${s.vmMemoryGb} GB","Maximum memory a virtual machine may use") {
            s.vmMemoryGb = cycle(listOf(1,2,4,6,8,12,16,24,32), s.vmMemoryGb) }
        line(8,"Default VM disk   ${s.vmDiskGb} GB","Sparse disk size proposed for new machines") {
            s.vmDiskGb = cycle(listOf(8,16,32,64,128), s.vmDiskGb) }
    }

    override fun extractRenderState(g: GuiGraphicsExtractor) {
        val x = ox
        val y = oy
        g.fill(x,y,x+w,y+h,0xf20f1620.toInt())
        g.fill(x,y,x+w,y+2,0xff63e3cc.toInt())
        val label = when(view) {
            View.DESK -> "${panels.size} panel${if (panels.size == 1) "" else "s"}"
            View.POSITION -> "Position & size"
            View.PICK -> "Choose a ${filter.label.lowercase()}   ${page+1} / ${maxOf(1,(rows.orEmpty().size+7)/8)}"
            View.CAPTURE -> "Capture quality"
            View.SETTINGS -> "Settings"
        }
        g.text(font,"UNICRAFT",x+10,y+10,0xff63e3cc.toInt())
        g.text(font,label,x+66,y+10,-1)
        g.fill(x+8,y+26,x+w-8,y+27,0xff2a3746.toInt())
        if (view == View.DESK && panels.isEmpty()) {
            g.centeredText(font,"Bring a macOS window, display or VM into the world",x+w/2,y+84,-1)
            g.centeredText(font,"Aim to place  ·  right-click snaps to blocks",x+w/2,y+100,0xffacbfce.toInt())
        }
        if (view == View.CAPTURE) {
            g.centeredText(font,"Adaptive quality may lower these for distant panels.",x+w/2,y+120,0xffacbfce.toInt())
        }
        val p = selected
        val status = when {
            note.isNotEmpty() -> note
            waiting -> "Looking for sources…"
            Layouts.warning.isNotEmpty() -> Layouts.warning
            view == View.PICK -> "Only the selected source is captured. Minecraft is never captured."
            view == View.SETTINGS -> "Saved to config/unicraft/settings.json"
            p == null -> "Layouts save locally. Connect to start sharing."
            p.source == null -> "Offline   ·   ${p.ref?.label ?: "no source"}"
            else -> when (NativeBridge.status(p.slot)) {
                1 -> "Live  ·  ${p.kind.label}  ·  ${p.limit} px  ·  ${p.fps} fps  ·  streams ${Desktop.streams}/${Settings.current.streams}" + (p.hotbar?.let { "  ·  slot ${it+1}" } ?: if (p.minimized) "  ·  minimized" else "")
                0 -> "Waiting for a frame. Make the source visible."
                else -> "Capture stopped. Choose a source to reconnect."
            }
        }
        g.text(font,font.plainSubstrByWidth(status,w-18),x+9,y+h-40,0xffacd6d7.toInt())
        super.extractRenderState(g)
        for (r in rowsDrawn) {
            val rx = x + r.x
            val ry = y + r.y
            if (r.selected) g.fill(rx, ry, rx + 2, ry + r.h, 0xff63e3cc.toInt())
            var tx = rx + 5
            val size = r.h - 4
            if (r.icon != null) Icons.draw(g, font, r.icon, r.title, tx, ry + 2, size)
            tx += size + 5
            val right = rx + r.w - (if (r.dot != null) 12 else 4)
            val name = font.plainSubstrByWidth(r.title, right - tx)
            val ty = ry + (r.h - 8) / 2
            g.text(font, name, tx, ty, -1)
            val after = tx + font.width(name) + (if (name.isEmpty()) 0 else 6)
            if (r.detail.isNotBlank() && after < right - 10)
                g.text(font, font.plainSubstrByWidth(r.detail, right - after), after, ty, 0xff8fa3b3.toInt())
            r.dot?.let { g.fill(rx + r.w - 9, ry + r.h / 2 - 2, rx + r.w - 5, ry + r.h / 2 + 2, it()) }
        }
    }
}
