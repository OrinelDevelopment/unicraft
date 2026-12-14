package com.orinel.unicraft.client

import com.orinel.unicraft.hardware.ComputerEntity
import com.orinel.unicraft.hardware.Device
import com.orinel.unicraft.hardware.DeviceBlock
import com.orinel.unicraft.hardware.DeviceConfig
import com.orinel.unicraft.hardware.MonitorEntity
import com.orinel.unicraft.hardware.ServerEntity
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientBlockEntityEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction

/**
 * Monitor blocks become panels whose transform derives from the block. Only the monitor's
 * owner captures anything, and only while its computer is powered on; everyone else sees
 * the dark screen of the block model.
 */
object MonitorPanels {
    val monitors = mutableSetOf<MonitorEntity>()
    val computers = mutableSetOf<ComputerEntity>()
    val servers = mutableSetOf<ServerEntity>()
    private const val RANGE = 64.0

    fun register() {
        ClientBlockEntityEvents.BLOCK_ENTITY_LOAD.register { entity, _ ->
            when (entity) {
                is MonitorEntity -> monitors += entity
                is ComputerEntity -> computers += entity
                is ServerEntity -> servers += entity
            }
        }
        ClientBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register { entity, _ ->
            when (entity) {
                is MonitorEntity -> monitors -= entity
                is ComputerEntity -> computers -= entity
                is ServerEntity -> servers -= entity
            }
        }
    }

    fun clear() { monitors.clear(); computers.clear(); servers.clear() }

    fun computer(pos: BlockPos?) = pos?.let { p -> computers.firstOrNull { it.blockPos == p && !it.isRemoved } }
    fun linked(computer: BlockPos) = monitors.filter { it.computer == computer && !it.isRemoved }

    private fun wanted(m: MonitorEntity): Boolean {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return false
        return !m.isRemoved && m.owner == player.uuid && m.kind.isNotEmpty() && m.key.isNotEmpty() &&
            computer(m.computer)?.powered == true &&
            player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(m.blockPos)) < RANGE * RANGE
    }

    fun update() {
        val active = monitors.filter(::wanted).associateBy { it.blockPos }
        // Drop panels whose monitor went away, was unpowered or reconfigured.
        for ((pos, panel) in Desktop.monitors.toMap()) {
            val m = active[pos]
            if (m == null || panel.ref != SourceRef(m.kind, m.key)) {
                panel.detach()
                Desktop.monitors.remove(pos)
            }
        }
        for ((pos, m) in active) {
            val panel = Desktop.monitors.getOrPut(pos) {
                val slot = Desktop.freeSlot() ?: return
                Panel(slot).also { it.ref = SourceRef(m.kind, m.key); it.monitor = pos; it.limit = 1920 }
            }
            place(panel, m)
            if (panel.source == null && Desktop.canStream()) {
                SourceCatalog.request()
                SourceCatalog.latest.firstOrNull { panel.ref!!.matches(it) }?.let { panel.attach(it) }
            }
        }
    }

    /** Screen surface of the block model: desk stand or wall mount, `size` blocks wide. */
    private fun place(panel: Panel, m: MonitorEntity) {
        val state = m.blockState
        if (!state.hasProperty(DeviceBlock.FACING)) return
        val facing: Direction = state.getValue(DeviceBlock.FACING)
        val wall = state.hasProperty(DeviceBlock.WALL) && state.getValue(DeviceBlock.WALL)
        val size = m.size.coerceIn(1, 4)
        panel.width = if (size == 1) 14f / 16f else size.toFloat()
        panel.framed = size > 1
        val height = (panel.width / panel.texture.aspect).toDouble()
        val c = net.minecraft.world.phys.Vec3.atCenterOf(m.blockPos)
        // Distance of the model's screen glass in front of the block centre.
        val front = (if (wall) -6.0 else 2.0) / 16.0 + 0.006
        val bottom: Double = if (wall) -height / 2.0 else 4.5 / 16.0 - 0.5
        panel.x = c.x + facing.stepX * front
        panel.z = c.z + facing.stepZ * front
        panel.y = if (wall) c.y else c.y + bottom + height / 2
        panel.yaw = when (facing) {
            Direction.NORTH -> 180f
            Direction.SOUTH -> 0f
            Direction.WEST -> -90f
            else -> 90f
        }
        panel.pitch = 0f
        panel.roll = 0f
    }

    fun send(pos: BlockPos, computer: BlockPos?, kind: String = "", key: String = "", size: Int = 1,
             powered: Boolean = false, name: String = "") {
        if (!ClientPlayNetworking.canSend(DeviceConfig.TYPE)) return
        ClientPlayNetworking.send(DeviceConfig(pos, computer?.asLong() ?: DeviceConfig.NO_LINK, kind, key, size, powered, name))
    }
}

object HardwareClient {
    fun registerClient() {
        MonitorPanels.register()
        DeviceBlock.open = { device, pos -> open(device, pos) }
    }

    private fun open(device: Device, pos: BlockPos) {
        val mc = Minecraft.getInstance()
        if (mc.gui.screen() != null) return
        when (device) {
            Device.COMPUTER -> mc.gui.setScreen(ComputerScreen(pos))
            Device.MONITOR -> {
                val m = MonitorPanels.monitors.firstOrNull { it.blockPos == pos }
                val computer = m?.computer ?: nearest(pos)?.blockPos
                if (computer == null) Placement.hint("Place a Unicraft Computer within 16 blocks")
                else {
                    if (m?.computer == null) MonitorPanels.send(pos, computer, m?.kind ?: "", m?.key ?: "", m?.size ?: 1)
                    mc.gui.setScreen(ComputerScreen(computer, pos))
                }
            }
            // The keyboard and mouse drive the nearest live monitor of the nearest computer.
            Device.KEYBOARD -> {
                val panel = Desktop.monitors.values.filter { it.live }.minByOrNull {
                    it.monitor!!.distSqr(pos) }
                if (panel == null) Placement.hint("No live monitor nearby. Power on a computer first.")
                else InteractionScreen.request(panel)
            }
            Device.MOUSE -> mc.gui.setScreen(DockScreen())
            Device.SERVER -> mc.gui.setScreen(VmScreen(pos))
        }
    }

    fun nearest(pos: BlockPos) = MonitorPanels.computers.filter { !it.isRemoved && it.blockPos.distSqr(pos) <= 256 }
        .minByOrNull { it.blockPos.distSqr(pos) }
}
