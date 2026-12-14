package com.orinel.unicraft.hardware

import com.orinel.unicraft.Unicraft
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.core.BlockPos
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceKey
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.material.MapColor

/**
 * Serverbound configuration of a device. `kind`/`key` describe a monitor source, `vm` a
 * server's machine, `size` a monitor's width and `computer` the monitor's link (or none).
 */
data class DeviceConfig(
    val pos: BlockPos, val computer: Long, val kind: String, val key: String,
    val size: Int, val powered: Boolean, val name: String,
) : CustomPacketPayload {
    override fun type() = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<DeviceConfig>(Unicraft.id("device_config"))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, DeviceConfig> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeBlockPos(p.pos); buf.writeLong(p.computer); buf.writeUtf(p.kind, 16)
                buf.writeUtf(p.key, 200); buf.writeVarInt(p.size); buf.writeBoolean(p.powered); buf.writeUtf(p.name, 64)
            },
            { buf -> DeviceConfig(buf.readBlockPos(), buf.readLong(), buf.readUtf(16), buf.readUtf(200),
                buf.readVarInt(), buf.readBoolean(), buf.readUtf(64)) })
        const val NO_LINK = Long.MIN_VALUE
    }
}

object Hardware {
    lateinit var COMPUTER: Block
    lateinit var MONITOR: Block
    lateinit var KEYBOARD: Block
    lateinit var MOUSE: Block
    lateinit var SERVER: Block
    lateinit var COMPUTER_ENTITY: BlockEntityType<ComputerEntity>
    lateinit var MONITOR_ENTITY: BlockEntityType<MonitorEntity>
    lateinit var SERVER_ENTITY: BlockEntityType<ServerEntity>
    val items = mutableListOf<Item>()
    const val REACH = 8.0
    private val log = org.slf4j.LoggerFactory.getLogger("unicraft")

    private fun block(name: String, device: Device, strength: Float, light: Int = 0): Block {
        val key = ResourceKey.create(Registries.BLOCK, Unicraft.id(name))
        val properties = BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(strength, 6f)
            .noOcclusion().lightLevel { light }.setId(key)
        val block = Registry.register(BuiltInRegistries.BLOCK, key,
            if (device == Device.MONITOR) MonitorBlock(properties) else DeviceBlock(properties, device))
        val itemKey = ResourceKey.create(Registries.ITEM, Unicraft.id(name))
        items += Registry.register(BuiltInRegistries.ITEM, itemKey,
            BlockItem(block, Item.Properties().setId(itemKey).useBlockDescriptionPrefix()))
        return block
    }

    private fun <T : DeviceEntity> entity(name: String, factory: BlockEntityType.BlockEntitySupplier<T>, block: Block) =
        Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Unicraft.id(name), BlockEntityType(factory, setOf(block)))

    fun register() {
        COMPUTER = block("computer", Device.COMPUTER, 2.5f, 3)
        MONITOR = block("monitor", Device.MONITOR, 1.5f)
        KEYBOARD = block("keyboard", Device.KEYBOARD, 0.5f)
        MOUSE = block("mouse", Device.MOUSE, 0.3f)
        SERVER = block("server", Device.SERVER, 3f, 4)
        COMPUTER_ENTITY = entity("computer", ::ComputerEntity, COMPUTER)
        MONITOR_ENTITY = entity("monitor", ::MonitorEntity, MONITOR)
        SERVER_ENTITY = entity("server", ::ServerEntity, SERVER)
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Unicraft.id("hardware"), FabricCreativeModeTab.builder()
            .title(Component.translatable("itemGroup.unicraft.hardware"))
            .icon { ItemStack(MONITOR) }
            .displayItems { _, output -> items.forEach { output.accept(it) } }
            .build())
        PayloadTypeRegistry.serverboundPlay().register(DeviceConfig.TYPE, DeviceConfig.CODEC)
        ServerPlayNetworking.registerGlobalReceiver(DeviceConfig.TYPE) { payload, context -> configure(payload, context) }
    }

    /** Validates reach, block type and ownership before changing a device. */
    private fun configure(p: DeviceConfig, context: ServerPlayNetworking.Context) {
        val player = context.player()
        val level = player.level()
        if (!level.isLoaded(p.pos) || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(p.pos)) > REACH * REACH) {
            log.debug("Rejected device configuration at {}: out of reach", p.pos)
            return
        }
        val entity = level.getBlockEntity(p.pos) as? DeviceEntity ?: return
        val uuid = player.uuid
        if (entity.owner != null && entity.owner != uuid && !player.permissions().hasPermission(
                net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)) {
            log.debug("Rejected device configuration at {}: not the owner", p.pos)
            return
        }
        entity.owner = uuid
        when (entity) {
            is MonitorEntity -> {
                entity.kind = p.kind.take(16)
                entity.key = p.key.take(200)
                entity.size = p.size.coerceIn(1, 4)
                entity.computer = if (p.computer == DeviceConfig.NO_LINK) null else BlockPos.of(p.computer)
                    .takeIf { it.distSqr(p.pos) <= 16 * 16 && level.getBlockEntity(it) is ComputerEntity }
            }
            is ComputerEntity -> {
                entity.powered = p.powered
                entity.name = p.name.take(32).ifBlank { "Computer" }
            }
            is ServerEntity -> entity.vm = p.key.take(64)
        }
        entity.changed()
    }
}
