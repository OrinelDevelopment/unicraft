package com.orinel.unicraft.hardware

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

enum class Device { COMPUTER, MONITOR, KEYBOARD, MOUSE, SERVER }

/**
 * One block class for all Unicraft hardware: horizontal facing (front toward the player),
 * device-specific shapes, and an optional block entity. Use opens the device's client
 * interface; all state changes go through the validated serverbound payload.
 */
open class DeviceBlock(properties: BlockBehaviour.Properties, val device: Device) : BaseEntityBlock(properties) {
    companion object {
        val FACING = HorizontalDirectionalBlock.FACING
        val WALL: BooleanProperty = BooleanProperty.create("wall")
        private fun shapes(vararg boxes: VoxelShape) = Shapes.rotateHorizontal(Shapes.or(Shapes.empty(), *boxes))
        private val COMPUTER = shapes(box(3.0, 0.0, 1.0, 13.0, 15.0, 15.0))
        private val DESK = shapes(box(4.0, 0.0, 5.0, 12.0, 1.0, 11.0), box(7.0, 1.0, 7.0, 9.0, 5.0, 9.0),
            box(0.0, 4.0, 6.0, 16.0, 16.0, 8.0))
        private val WALL_SCREEN = shapes(box(0.0, 2.0, 14.0, 16.0, 14.0, 16.0))
        private val KEYBOARD = shapes(box(1.0, 0.0, 4.0, 15.0, 1.5, 12.0))
        private val MOUSE = shapes(box(6.0, 0.0, 5.0, 10.0, 1.5, 10.0))
        /** The device's own hook into the client (set by the client initializer). */
        @JvmField var open: (Device, BlockPos) -> Unit = { _, _ -> }
    }

    init {
        var state = stateDefinition.any().setValue(FACING, Direction.NORTH)
        if (state.hasProperty(WALL)) state = state.setValue(WALL, false)
        registerDefaultState(state)
    }

    // Runs inside the Block constructor, before subclass fields exist: no use of `device` here.
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val face = context.clickedFace
        // Monitors placed against the side of a block mount on that wall.
        if (device == Device.MONITOR && face.axis.isHorizontal)
            return defaultBlockState().setValue(FACING, face).setValue(WALL, true)
        return defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val facing = state.getValue(FACING)
        return when (device) {
            Device.COMPUTER -> COMPUTER[facing]!!
            Device.MONITOR -> (if (state.hasProperty(WALL) && state.getValue(WALL)) WALL_SCREEN else DESK)[facing]!!
            Device.KEYBOARD -> KEYBOARD[facing]!!
            Device.MOUSE -> MOUSE[facing]!!
            Device.SERVER -> Shapes.block()
        }
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        state.rotate(mirror.getRotation(state.getValue(FACING)))

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity? = when (device) {
        Device.COMPUTER -> ComputerEntity(pos, state)
        Device.MONITOR -> MonitorEntity(pos, state)
        Device.SERVER -> ServerEntity(pos, state)
        else -> null
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (level.isClientSide) open(device, pos)
        return InteractionResult.SUCCESS
    }
}

/** Monitors additionally mount on walls. */
class MonitorBlock(properties: BlockBehaviour.Properties) : DeviceBlock(properties, Device.MONITOR) {
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, WALL)
    }
}
