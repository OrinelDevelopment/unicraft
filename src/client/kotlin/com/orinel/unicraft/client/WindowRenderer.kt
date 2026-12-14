package com.orinel.unicraft.client

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext
import net.minecraft.client.renderer.rendertype.RenderTypes
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer

object WindowRenderer {

	fun render(context: LevelSubmitContext) {
		if (!WindowTexture.update()) return

		val camera = context.levelState().cameraRenderState.pos
		val stack = context.poseStack()

		stack.pushPose()
		stack.translate(-camera.x, 100.0 - camera.y, -camera.z)

		context.submitNodeCollector()
			.submitCustomGeometry(
				stack,
				RenderTypes.entityCutout(WindowTexture.id)
			) { pose, buffer ->

				vertex(pose, buffer, -1f, 0f, 0f, 1f)
				vertex(pose, buffer, 1f, 0f, 1f, 1f)
				vertex(pose, buffer, 1f, 1f, 1f, 0f)
				vertex(pose, buffer, -1f, 1f, 0f, 0f)
			}

		stack.popPose()
	}

	private fun vertex(
		pose: PoseStack.Pose,
		buffer: VertexConsumer,
		x: Float,
		y: Float,
		u: Float,
		v: Float
	) {
		buffer.addVertex(pose, x, y, 0f)
			.setColor(-1)
			.setUv(u, v)
			.setOverlay(655360)
			.setLight(15728880)
			.setNormal(pose, 0f, 0f, 1f)
	}
}
