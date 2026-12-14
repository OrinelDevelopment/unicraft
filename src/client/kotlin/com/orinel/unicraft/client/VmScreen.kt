package com.orinel.unicraft.client

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.ConfirmScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.BlockPos

/**
 * Virtual machine manager, opened from a Unicraft Server block (or the manager). Machines are
 * real Virtualization.framework guests; nothing is downloaded and disks are only created or
 * deleted after confirmation.
 */
class VmScreen(private val server: BlockPos?) : Screen(text("Virtual machines")) {
    private val w = 360
    private val h = 236
    private val ox get() = (width - w) / 2
    private val oy get() = (height - h) / 2
    private var selected: String? = null
    private var creating = false
    private var note = ""
    private var name: EditBox? = null
    private var cpus = minOf(2, Settings.current.vmCpus)
    private var memory = minOf(4, Settings.current.vmMemoryGb)
    private var disk = Settings.current.vmDiskGb
    private var iso: String? = null
    private var backend = VmBackend.VZ
    private var signature = 0
    /** ISO library view; `target` is the machine (or the new-machine form, "") an ISO is chosen for. */
    private var library = false
    private var target: String? = null
    private var chosen: String? = null
    private var page = 0

    override fun isPauseScreen() = false

    override fun tick() {
        val now = listOf(Vms.list().map { it.name to Vms.state(it.name) }, IsoLibrary.entries, IsoLibrary.scanning).hashCode()
        if (now != signature) { signature = now; if (!creating || library) rebuildWidgets() }
    }

    private fun button(x: Int, y: Int, bw: Int, label: String, enabled: Boolean = true, tip: String? = null, action: () -> Unit) {
        val caption = if (font.width(label) <= bw - 8) label else font.plainSubstrByWidth(label, bw - 14) + "…"
        addRenderableWidget(FlatButton(ox + x, oy + y, bw, 18, text(caption),
            { action(); if (minecraft.gui.screen() === this) rebuildWidgets() })).apply {
                active = enabled
                (tip ?: label.takeIf { caption != label })?.let { setTooltip(Tooltip.create(text(it))) }
            }
    }

    private fun confirm(title: String, body: String, yes: String, action: () -> Unit) {
        val back = this
        minecraft.gui.setScreen(ConfirmScreen({ ok -> if (ok) action(); minecraft.gui.setScreen(back) },
            text(title), text(body), text(yes), text("Cancel")))
    }

    /** Opens the ISO library, optionally to choose media for a machine ("" = the new-machine form). */
    private fun openLibrary(forTarget: String?) {
        library = true
        target = forTarget
        chosen = null
        page = 0
        IsoLibrary.rescan()
    }

    private fun use(entry: IsoLibrary.Entry) {
        val t = target
        IsoLibrary.remember(entry.path)
        if (t == "") {
            iso = entry.path
            // Pick a backend that can boot this architecture.
            if (entry.arch != IsoArch.UNKNOWN && backend !in entry.arch.backends) entry.arch.backends.firstOrNull()?.let { backend = it }
            note = "Media: ${entry.name} (${entry.arch.label})"
        } else if (t != null) {
            val vm = Vms.load(t) ?: return
            val machine = VmBackend.of(vm.backend)
            if (entry.arch != IsoArch.UNKNOWN && machine !in entry.arch.backends) {
                note = "${entry.name} is ${entry.arch.label}; ${machine.label} cannot boot it here"
                return
            }
            Vms.save(vm.copy(iso = entry.path))
            note = "Attached ${entry.name}"
        }
        library = false
        target = null
    }

    private fun libraryView() {
        val list = IsoLibrary.entries
        val pageSize = 7
        list.drop(page * pageSize).take(pageSize).forEachIndexed { i, e ->
            val mark = if (e.path == chosen) "› " else ""
            val size = if (e.present) "%.1f GB".format(java.util.Locale.ROOT, e.size / 1e9) else "missing"
            button(8, 30 + i * 20, w - 16, "$mark${e.name}  ·  ${e.arch.label}  ·  $size  ·  ${e.origin}",
                tip = e.path + if (e.present) "" else "\nNot reachable right now (drive unplugged or file moved)") { chosen = e.path; note = "" }
        }
        val entry = list.firstOrNull { it.path == chosen }
        val y = h - 48
        button(8, y, 82, "Add ISO…", tip = "Remember an ISO where it is. Nothing is copied.") {
            NativeBridge.chooseFile("Add an installation ISO")?.let { IsoLibrary.remember(it); chosen = it }
        }
        button(94, y, 82, "Add folder…", tip = "Scan a folder or drive (for example a Ventoy stick) for ISOs") {
            NativeBridge.chooseDirectory("Choose a folder with ISOs")?.let { IsoLibrary.addFolder(it) }
        }
        button(180, y, 60, "Rescan", !IsoLibrary.scanning) { IsoLibrary.rescan() }
        button(244, y, 52, "<", page > 0) { page-- }
        button(300, y, 52, ">", (page + 1) * pageSize < list.size) { page++ }
        val forgettable = entry != null && entry.origin == "Added"
        button(8, h - 26, 82, "Forget", forgettable, "Remove from the list. The file is not deleted.") {
            IsoLibrary.forget(entry!!.path); chosen = null
        }
        val folder = IsoLibrary.folders.firstOrNull { entry?.origin == "Folder ${java.nio.file.Path.of(it).fileName}" }
        button(94, h - 26, 82, "Forget folder", folder != null, "Stop scanning this folder. Nothing is deleted.") {
            IsoLibrary.forget(folder!!); chosen = null
        }
        if (target != null) button(180, h - 26, 96, "Use this ISO", entry?.present == true) { use(entry!!) }
        button(w - 74, h - 26, 66, "Back") { library = false; target = null }
    }

    override fun init() {
        if (library) { libraryView(); return }
        if (creating) { form(); return }
        val machines = Vms.list()
        if (selected == null || machines.none { it.name == selected }) selected = machines.firstOrNull()?.name
        machines.take(8).forEachIndexed { i, vm ->
            val state = Vms.state(vm.name)
            val mark = if (vm.name == selected) "› " else ""
            button(8, 30 + i * 20, 140, "$mark${vm.name}  ·  $state") { selected = vm.name; note = "" }
        }
        button(8, h - 26, 96, "+ New machine") { creating = true; iso = null; note = "" }
        button(108, h - 26, 80, "ISO library") { openLibrary(null) }
        button(w - 74, h - 26, 66, "Done") { onClose() }
        val vm = machines.firstOrNull { it.name == selected } ?: return
        val state = Vms.state(vm.name)
        val on = Vms.running.containsKey(vm.name)
        val col1 = 156
        val col2 = 258
        var y = 30
        fun row(a: String, aOn: Boolean, aTip: String?, aAction: () -> Unit, b: String?, bOn: Boolean = true, bTip: String? = null, bAction: () -> Unit = {}) {
            button(col1, y, 98, a, aOn, aTip, aAction)
            if (b != null) button(col2, y, 94, b, bOn, bTip, bAction)
            y += 20
        }
        row("Start", !on, "Boot or resume from a suspended state", { note = Vms.start(vm.name) ?: "Starting ${vm.name}" },
            "Shut down", on, "ACPI power button: the guest shuts down cleanly", { Vms.stop(vm.name) })
        row("Restart", on, null, { Vms.restart(vm.name) },
            "Force stop", on, "Like pulling the power cord", {
                confirm("Force stop ${vm.name}?", "Unsaved guest data may be lost.", "Force stop") { Vms.kill(vm.name) }
            })
        row(if (state == "paused") "Resume" else "Pause", on, null,
            { if (state == "paused") Vms.resume(vm.name) else Vms.pause(vm.name) },
            "Suspend", on, "Save the running guest to disk and quit (Apple silicon, macOS 14+)", { Vms.suspend(vm.name) })
        row("Show in world", on && Vms.frames(vm.name) != null, "Place the VM display as a panel", { show(vm.name) },
            "Desktop mode", on && Vms.frames(vm.name) != null, null, {
                val panel = Desktop.all.firstOrNull { it.source?.vm == vm.name && it.live }
                if (panel == null) note = "Show it in the world first" else { onClose(); DesktopMode.enter(panel) }
            })
        row("Install media…", !on, "Choose an ISO from the library. It is attached read-only and never copied.", {
            openLibrary(vm.name)
        }, "Eject media", !on && vm.iso != null, null, { Vms.save(vm.copy(iso = null)); note = "Media ejected" })
        val layout = vm.keyboard ?: GuestLayout.US
        button(col1, y+20, 196, "Guest keyboard   $layout", !on,
            "Match the guest keymap. Physical forwards key positions unchanged.") {
            Vms.save(vm.copy(keyboard = GuestLayout.entries[(layout.ordinal+1)%GuestLayout.entries.size]))
        }
        row("Delete…", !on, "Removes the machine and its disk", {
            confirm("Delete ${vm.name}?", "Its ${vm.diskGb} GB disk and settings are permanently removed. This cannot be undone.", "Delete") {
                note = if (Vms.delete(vm.name)) "Deleted ${vm.name}" else "Could not delete"
                selected = null
            }
        }, if (server != null) "Use on this server" else null, true, "This server block shows the machine", {
            MonitorPanels.send(server!!, null, key = vm.name); note = "Assigned to this server"
        })
    }

    private fun show(name: String) {
        val source = Vms.resolve(emptyList()).firstOrNull { it.vm == name } ?: run { note = "No display yet"; return }
        val existing = Desktop.panels.firstOrNull { it.source?.vm == name }
        if (existing != null) { Dock.restore(existing); Dock.look(existing); onClose(); return }
        val slot = Desktop.freeSlot() ?: run { note = "All slots are in use"; return }
        val panel = Panel(slot)
        if (!panel.attach(source)) { note = "Could not open the display"; return }
        panel.width = 3f
        Desktop.panels.add(panel)
        Placement.start(panel, true)
    }

    private fun form() {
        val box = EditBox(font, ox + 90, oy + 34, 160, 18, text("Name"))
        box.setMaxLength(40)
        box.value = name?.value ?: "Linux"
        name = box
        addRenderableWidget(box)
        val s = Settings.current
        fun cycle(values: List<Int>, current: Int) = values[(values.indexOf(current) + 1).mod(values.size)]
        button(90, 58, 160, "Cores   $cpus", tip = "Up to ${s.vmCpus} (Settings)") { cpus = cycle((1..s.vmCpus).toList(), cpus) }
        button(90, 80, 160, "Memory   $memory GB", tip = "Up to ${s.vmMemoryGb} GB (Settings)") {
            memory = cycle(listOf(1, 2, 4, 6, 8, 12, 16, 24, 32).filter { it <= s.vmMemoryGb }, memory) }
        button(90, 102, 160, "Disk   $disk GB (sparse)") { disk = cycle(listOf(8, 16, 32, 64, 128), disk) }
        button(90, 146, 160, backend.label, tip = "QEMU options appear when QEMU is installed") {
            val options = VmBackend.entries.filter { it.available }
            backend = options[(options.indexOf(backend) + 1).mod(options.size)]
        }
        button(90, 124, 160, iso?.substringAfterLast('/') ?: "Installation media…", tip = "Choose from the ISO library; the backend follows the ISO's architecture") {
            openLibrary("")
        }
        button(8, h - 26, 70, "Back") { creating = false }
        button(w - 104, h - 26, 96, "Create…") {
            val n = box.value.trim()
            confirm("Create $n?", "A sparse disk of up to $disk GB is created in ${Vms.dir(n)}. " +
                "It only uses space as the guest writes.", "Create") {
                note = Vms.create(n, cpus, memory, disk, iso, backend) ?: "Created $n"
                if (note.startsWith("Created")) { creating = false; selected = n }
            }
        }
    }

    override fun extractRenderState(g: GuiGraphicsExtractor) {
        val x = ox
        val y = oy
        g.fill(x, y, x + w, y + h, 0xf20f1620.toInt())
        g.fill(x, y, x + w, y + 2, 0xff63e3cc.toInt())
        g.text(font, "VIRTUAL MACHINES", x + 10, y + 11, 0xff63e3cc.toInt())
        if (server != null) g.text(font, "Server ${server.x}, ${server.y}, ${server.z}", x + 120, y + 11, 0xffacbfce.toInt())
        g.fill(x + 8, y + 25, x + w - 8, y + 26, 0xff2a3746.toInt())
        if (library) {
            val forWhat = when (target) { null -> ""; "" -> "  ·  for the new machine"; else -> "  ·  for $target" }
            g.text(font, "ISO library$forWhat", x + 130, y + 11, 0xffacbfce.toInt())
            if (IsoLibrary.entries.isEmpty()) g.centeredText(font,
                if (IsoLibrary.scanning) "Scanning…" else "No ISOs yet. Add an ISO or a folder; files stay where they are.",
                x + w / 2, y + 100, 0xffacbfce.toInt())
        } else if (creating) {
            g.text(font, "Name", x + 10, y + 39, -1)
            g.text(font, "Backend", x + 10, y + 151, -1)
            g.text(font, "Nothing is downloaded. Choose your own installation media.", x + 10, y + 172, 0xffacbfce.toInt())
        } else if (Vms.list().isEmpty())
            g.centeredText(font, "No machines yet. Create one and choose an ISO.", x + w / 2, y + 100, 0xffacbfce.toInt())
        val vm = selected?.let { Vms.load(it) }
        val pick = IsoLibrary.entries.firstOrNull { it.path == chosen }
        val status = note.ifEmpty {
            if (library) return@ifEmpty pick?.let { e ->
                if (!e.present) "Not reachable: reconnect the drive or forget it"
                else "Boots with: " + e.arch.backends.joinToString(", ") { it.label }.ifEmpty { "no backend on this Mac" }
            } ?: "ISOs are used where they are, read-only. Mounted drives are scanned automatically."
            vm?.let { "${VmBackend.of(it.backend).label} · ${it.cpus} cores · ${it.memoryMB / 1024} GB · ${it.diskGb} GB" +
                (it.iso?.let { iso -> " · ${iso.substringAfterLast('/')}" } ?: "") } ?: ""
        }
        g.text(font, font.plainSubstrByWidth(status, w - 18), x + 9, y + h - 40, 0xffacd6d7.toInt())
        super.extractRenderState(g)
    }
}
