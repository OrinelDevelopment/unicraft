package com.orinel.unicraft

import com.orinel.unicraft.hardware.Hardware
import net.fabricmc.api.ModInitializer
import net.minecraft.resources.Identifier

object Unicraft : ModInitializer {
	const val MOD_ID: String = "unicraft"

	override fun onInitialize() {
		Hardware.register()
	}

	fun id(path: String): Identifier
		= Identifier.fromNamespaceAndPath(MOD_ID, path)
}
