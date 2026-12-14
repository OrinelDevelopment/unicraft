package com.orinel.unicraft.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.world.phys.AABB
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Submits every visible panel (free or monitor-bound, any source kind) through the single
 * unlit window pipeline. Vertex colour carries flags: r focus, g mode, b button state.
 */
object WindowRenderer {
    private const val CONTENT = 0
    private const val FACE = 1
    private const val SIDE = 2
    private const val BUTTON = 3
    private var frame = 0L

    var camera: CameraRenderState? = null
        private set

    fun clear() { camera = null; Spatial.clear() }

    private fun flags(focus: Boolean, mode: Int, b: Int = 0) =
        (255 shl 24) or ((if (focus) 255 else 0) shl 16) or (mode shl 8) or b

    fun render(context: LevelSubmitContext) {
        val state = context.levelState().cameraRenderState
        camera = state
        frame++
        Spatial.update(state)
        Placement.update(state)
        MonitorPanels.update()
        val camera = state.pos
        val controlling = InteractionScreen.active
        val stack = context.poseStack()
        val panels = Desktop.all.sortedBy { it.order }
        panels.forEachIndexed { rank, p -> p.lift = if (p.monitor != null) 0.0 else rank * 0.0025 }
        Crosshair.frame()
        val height = Minecraft.getInstance().window.height.toDouble()
        val focal = abs(state.projectionMatrix.m11()).coerceAtLeast(0.01f) * height / 2
        for (panel in panels) {
            if (panel.source == null || panel.minimized || NativeBridge.status(panel.slot) != 1) continue
            if (panel.hotbar != null) {
                if (frame % 15 == 0L) adapt(panel, false, Double.POSITIVE_INFINITY, focal)
                continue
            }
            val origin = Spatial.origin(panel)
            val radius = panel.width * 0.6 * hypot(1.0, 1.0/panel.texture.aspect) + 0.4
            val visible = state.cullFrustum.isVisible(AABB(
                origin.x-radius,origin.y-radius,origin.z-radius,
                origin.x+radius,origin.y+radius,origin.z+radius
            ))
            if (frame % 15 == 0L) adapt(panel, visible, origin.distanceTo(camera), focal)
            if (!visible && panel.texture.ready && controlling?.panel !== panel) continue
            val size = panel.texture.size
            if (!panel.texture.update() || !visible) continue
            if (size != panel.texture.size || frame % 30 == 0L) panel.syncNative((controlling ?: Crosshair.resizing)?.takeIf { it.panel === panel }?.resizing ?: 0)
            val c = Chrome(panel.width, panel.height)
            val half = c.halfW.toFloat()
            val h = c.halfH.toFloat()
            val focus = controlling?.panel === panel || Placement.panel === panel
            stack.pushPose()
            stack.translate(origin.x - camera.x, origin.y - camera.y, origin.z - camera.z)
            stack.rotate(Spatial.rotation(panel))
            val material = panel.texture.material
            val hover = (controlling?.hover ?: Crosshair.hover)?.takeIf { it.panel === panel }
            context.submitNodeCollector().submitCustomGeometry(stack, material) { pose, buffer ->
                if (panel.framed) chrome(pose, buffer, c, focus, hover, panel.monitor == null)
                val f = flags(focus, CONTENT)
                vertex(pose, buffer, f, -half, -h, 0f, 0f, 1f)
                vertex(pose, buffer, f, half, -h, 0f, 1f, 1f)
                vertex(pose, buffer, f, half, h, 0f, 1f, 0f)
                vertex(pose, buffer, f, -half, h, 0f, 0f, 0f)
            }
            stack.popPose()
        }
    }

    /** Backplate with a title strip, a back face and four sides, plus three title buttons. */
    private fun chrome(pose: PoseStack.Pose, buffer: VertexConsumer, c: Chrome, focus: Boolean, hover: SurfaceHit?, title: Boolean) {
        val x0 = (-c.halfW - c.border).toFloat()
        val x1 = (c.halfW + c.border).toFloat()
        val y0 = (-c.halfH - c.border).toFloat()
        val y1 = (c.halfH + if (title) c.bar else c.border).toFloat()
        val front = -0.003f
        val back = -(c.bar * 0.4).toFloat()
        val face = flags(focus, FACE)
        val side = flags(false, SIDE)
        quad(pose, buffer, face, x0, y0, x1, y1, front)
        quad(pose, buffer, side, x1, y0, x0, y1, back)
        // Sides: left, right, bottom, top.
        fun wall(ax: Float, ay: Float, bx: Float, by: Float) {
            vertex(pose, buffer, side, ax, ay, back, 0f, 0f)
            vertex(pose, buffer, side, bx, by, back, 1f, 0f)
            vertex(pose, buffer, side, bx, by, front, 1f, 1f)
            vertex(pose, buffer, side, ax, ay, front, 0f, 1f)
        }
        wall(x0, y1, x0, y0)
        wall(x1, y0, x1, y1)
        wall(x0, y0, x1, y0)
        wall(x1, y1, x0, y1)
        if (title) for (i in 0 until Chrome.buttons) {
            val (bx, by) = c.button(i)
            val r = c.radius.toFloat()
            val lit = hover?.region == Region.BUTTON && hover.button == i
            quad(pose, buffer, flags(focus, BUTTON, i + if (lit) 8 else 0),
                bx.toFloat() - r, by.toFloat() - r, bx.toFloat() + r, by.toFloat() + r, 0.0015f)
        }
    }

    private fun quad(pose: PoseStack.Pose, buffer: VertexConsumer, f: Int, x0: Float, y0: Float, x1: Float, y1: Float, z: Float) {
        vertex(pose, buffer, f, x0, y0, z, 0f, 1f)
        vertex(pose, buffer, f, x1, y0, z, 1f, 1f)
        vertex(pose, buffer, f, x1, y1, z, 1f, 0f)
        vertex(pose, buffer, f, x0, y1, z, 0f, 0f)
    }

    /**
     * Adaptive capture: match stream resolution to on-screen size (a dynamic level of detail
     * at the source) and slow streams that are off-screen or small.
     */
    private fun adapt(panel: Panel, visible: Boolean, distance: Double, focal: Double) {
        val settings = Settings.current
        val cap = minOf(panel.limit, settings.maxEdge)
        val fps = minOf(panel.fps, settings.maxFps)
        val (limit, rate) = if (!settings.adaptive || InteractionScreen.active?.panel === panel
            || DesktopMode.panel === panel) cap to fps
        else {
            val pixels = (panel.scaleReference.takeIf { it > 0 } ?: panel.width) * focal / distance.coerceAtLeast(0.05) * 1.3
            val edge = Desktop.limits.firstOrNull { it >= pixels } ?: Desktop.limits.last()
            val limit = edge.coerceIn(640, cap)
            when {
                !visible -> limit to minOf(fps, 2)
                pixels < 320 -> limit to minOf(fps, 10)
                else -> limit to fps
            }
        }
        val key = limit.toLong() shl 32 or rate.toLong()
        if (panel.tuned == key) return
        if (panel.tuned != 0L || key != (cap.toLong() shl 32 or fps.toLong())) NativeBridge.tune(panel.slot, limit, rate)
        panel.tuned = key
    }

    private fun vertex(pose: PoseStack.Pose, buffer: VertexConsumer, flags: Int, x: Float, y: Float, z: Float, u: Float, v: Float) {
        buffer.addVertex(pose, x, y, z).setColor(flags).setUv(u, v)
    }

    private fun vertex(pose: PoseStack.Pose, buffer: VertexConsumer, flags: Int, x: Float, y: Float, u: Float, v: Float) =
        vertex(pose, buffer, flags, x, y, 0f, u, v)
}
