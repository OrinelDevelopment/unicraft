package com.orinel.unicraft.client

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext
import net.minecraft.client.renderer.rendertype.RenderTypes
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.world.phys.AABB
import net.minecraft.client.Minecraft
import com.mojang.blaze3d.vertex.VertexConsumer

object WindowRenderer {

    var camera: CameraRenderState? = null
        private set

    fun clear() { camera = null }

    fun render(context: LevelSubmitContext) {
        val state = context.levelState().cameraRenderState
        camera = state
        val camera = state.pos
        val controlling = Minecraft.getInstance().gui.screen() as? InteractionScreen
        val stack = context.poseStack()
        for (panel in Desktop.panels) {
            if (panel.source == null || NativeBridge.status(panel.slot) != 1) continue
            val radius = panel.width * 0.5 * kotlin.math.hypot(1.0,1.0/panel.texture.aspect)
            val visible = state.cullFrustum.isVisible(AABB(
                panel.x-radius,panel.y-radius,panel.z-radius,
                panel.x+radius,panel.y+radius,panel.z+radius
            ))
            if (!visible && panel.texture.ready && controlling?.panel !== panel) continue
            if (!panel.texture.update() || !visible) continue
            val half = panel.width / 2
            val h = half / panel.texture.aspect
            stack.pushPose()
            stack.translate(panel.x - camera.x, panel.y - camera.y, panel.z - camera.z)
            stack.rotate(Axis.YP.rotationDegrees(panel.yaw))
            stack.rotate(Axis.XP.rotationDegrees(panel.pitch))
            context.submitNodeCollector().submitCustomGeometry(
                stack, RenderTypes.entityTranslucent(panel.texture.id, false)
            ) { pose, buffer ->
                vertex(pose, buffer, -half, -h, 0f, 1f)
                vertex(pose, buffer, half, -h, 1f, 1f)
                vertex(pose, buffer, half, h, 1f, 0f)
                vertex(pose, buffer, -half, h, 0f, 0f)
            }
            stack.popPose()
        }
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
