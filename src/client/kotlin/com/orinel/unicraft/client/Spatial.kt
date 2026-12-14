package com.orinel.unicraft.client

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.abs

data class Ray(val origin: Vec3, val direction: Vec3) {
    fun point(t: Double) = origin.add(direction.scale(t))

    fun block(range: Double): net.minecraft.world.phys.BlockHitResult? {
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return null
        return mc.level?.clip(ClipContext(origin,point(range),ClipContext.Block.VISUAL,
            ClipContext.Fluid.NONE,player))?.takeUnless { it.type == HitResult.Type.MISS }
    }
}

data class SurfaceHit(val panel: Panel, val u: Double, val v: Double, val distance: Double)

object Spatial {
    private val inverse = Matrix4f()
    private var eye: Vec3? = null
    private val projection = Matrix4f()
    private var projected = false

    // GameRenderer applies view bob, hurt and portal transforms after camera extraction.
    @JvmStatic fun projection(matrix: Matrix4f) {
        projection.set(matrix)
        projected = true
    }

    fun update(state: CameraRenderState) {
        eye = state.pos
        inverse.set(if (projected) projection else state.projectionMatrix)
            .mul(state.viewRotationMatrix).invert()
    }

    fun clear() { eye = null; projected = false }

    // Normalized GUI coordinates, top-left origin. 26.4 uses reversed depth.
    fun ray(x: Double = 0.5, y: Double = 0.5): Ray? {
        val camera = eye ?: return null
        fun unproject(depth: Float): Vec3 {
            val p = inverse.transformProject(Vector3f((2*x-1).toFloat(),(1-2*y).toFloat(),depth))
            return Vec3(p.x.toDouble(),p.y.toDouble(),p.z.toDouble())
        }
        val near = unproject(1f)
        val delta = unproject(0.5f).subtract(near)
        if (!delta.lengthSqr().isFinite() || delta.lengthSqr() < 1e-12) return null
        return Ray(camera.add(near),delta.normalize())
    }

    fun rotation(p: Panel) = Quaternionf().rotationYXZ(
        Math.toRadians(p.yaw.toDouble()).toFloat(), Math.toRadians(p.pitch.toDouble()).toFloat(),
        Math.toRadians(p.roll.toDouble()).toFloat())

    fun intersect(ray: Ray, panel: Panel, clamp: Boolean = false): SurfaceHit? {
        val inv = rotation(panel).conjugate()
        fun local(v: Vec3) = Vector3f(v.x.toFloat(),v.y.toFloat(),v.z.toFloat()).rotate(inv)
        val eye = local(ray.origin.subtract(panel.x,panel.y,panel.z))
        val dir = local(ray.direction)
        if (abs(dir.z) < 1e-6f) return null
        val t = -eye.z / dir.z
        if (!t.isFinite() || t <= 0) return null
        val u = 0.5 + (eye.x + dir.x*t) / panel.width
        val v = 0.5 - (eye.y + dir.y*t) * panel.texture.aspect / panel.width
        if (!clamp && (u !in 0.0..1.0 || v !in 0.0..1.0)) return null
        return SurfaceHit(panel,u.coerceIn(0.0,0.999999),v.coerceIn(0.0,0.999999),t.toDouble())
    }

    /** Placement, direct control, or an opaque window pixel nearer than any block under the crosshair. */
    @JvmStatic fun coversOutline(): Boolean =
        Placement.panel != null || Minecraft.getInstance().gui.screen() is InteractionScreen || pick() != null

    fun pick(x: Double = 0.5, y: Double = 0.5): SurfaceHit? {
        val ray = ray(x,y) ?: return null
        val hit = Desktop.panels.asSequence()
            .filter { it.texture.ready && it.source != null && NativeBridge.status(it.slot) == 1 }
            .mapNotNull { intersect(ray,it) }
            .filter { it.panel.texture.opaqueAt(it.u,it.v) }
            .minByOrNull { it.distance } ?: return null
        return hit.takeIf { ray.block(it.distance) == null }
    }
}
