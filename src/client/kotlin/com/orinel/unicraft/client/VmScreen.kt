package com.orinel.unicraft.client

import net.minecraft.core.BlockPos
import net.minecraft.client.gui.screens.Screen

/** Virtual machine manager opened from a Unicraft Server. Implemented with the VM milestone. */
class VmScreen(private val pos: BlockPos?) : Screen(text("Virtual machines"))
