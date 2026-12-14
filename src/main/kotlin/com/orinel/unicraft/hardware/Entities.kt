package com.orinel.unicraft.hardware

import net.minecraft.core.BlockPos
import net.minecraft.core.HolderGetter
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import java.util.UUID

/** Shared persistence and client sync for hardware block entities. */
abstract class DeviceEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : BlockEntity(type, pos, state) {
    /** The player whose Mac provides this device's sources. Other clients never capture for it. */
    var owner: UUID? = null

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        owner?.let { output.putString("owner", it.toString()) }
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        owner = input.getString("owner").map { runCatching { UUID.fromString(it) }.getOrNull() }.orElse(null)
    }

    override fun getUpdatePacket() = ClientboundBlockEntityDataPacket.create(this)
    override fun getUpdateTag(registries: HolderGetter.Provider): CompoundTag = saveCustomOnly(registries)

    fun changed() {
        setChanged()
        val level = level ?: return
        level.sendBlockUpdated(blockPos, blockState, blockState, 3)
    }
}

class ComputerEntity(pos: BlockPos, state: BlockState) : DeviceEntity(Hardware.COMPUTER_ENTITY, pos, state) {
    var powered = false
    var name = "Computer"

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.putBoolean("powered", powered)
        output.putString("name", name)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        powered = input.getBooleanOr("powered", false)
        name = input.getStringOr("name", "Computer").take(32)
    }
}

/** A monitor shows one source: a macOS window (by app), a display (by name) or a VM (by name). */
class MonitorEntity(pos: BlockPos, state: BlockState) : DeviceEntity(Hardware.MONITOR_ENTITY, pos, state) {
    var computer: BlockPos? = null
    var kind = ""
    var key = ""
    /** Screen width in blocks (1–4). */
    var size = 1

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        computer?.let { output.putLong("computer", it.asLong()) }
        output.putString("kind", kind)
        output.putString("key", key)
        output.putInt("size", size)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        computer = input.getLong("computer").map(BlockPos::of).orElse(null)
        kind = input.getStringOr("kind", "").take(16)
        key = input.getStringOr("key", "").take(200)
        size = input.getIntOr("size", 1).coerceIn(1, 4)
    }
}

/** A server hosts one of the owner's saved virtual machines (by name). */
class ServerEntity(pos: BlockPos, state: BlockState) : DeviceEntity(Hardware.SERVER_ENTITY, pos, state) {
    var vm = ""

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.putString("vm", vm)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        vm = input.getStringOr("vm", "").take(64)
    }
}
