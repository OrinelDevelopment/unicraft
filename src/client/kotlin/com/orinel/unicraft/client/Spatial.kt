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

enum class Region { CONTENT, TITLE, BUTTON, EDGE }

/** Edge bits used for native resizing: which window edges move. */
object Edges { const val LEFT = 1; const val TOP = 2; const val RIGHT = 4; const val BOTTOM = 8 }

/**
 * A ray hit on a panel. `x`/`y` are panel-local blocks from the center, `u`/`v` content
 * coordinates (may lie outside 0..1 on the frame), `edges` and `button` describe chrome.
 */
data class SurfaceHit(
    val panel: Panel, val u: Double, val v: Double, val distance: Double,
    val region: Region = Region.CONTENT, val x: Double = 0.0, val y: Double = 0.0,
    val edges: Int = 0, val button: Int = -1,
)

/** Window chrome dimensions in blocks, derived from the panel width. */
class Chrome(width: Float, height: Float) {
    val halfW = width / 2.0
    val halfH = height / 2.0
    val bar = (width * 0.055).coerceIn(0.045, 0.32)
    val border = bar * 0.32
    val radius = bar * 0.24
    fun button(i: Int) = Pair(-halfW + bar * (0.55 + i * 0.75), halfH + bar / 2)

    companion object {
        /** Close, minimize, maximize, in macOS order. */
        val buttons = 3
    }
}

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

    /** Render and hit-test origin: the panel lifted along its normal by its stacking rank. */
    fun origin(p: Panel): Vec3 {
        if (p.lift == 0.0) return Vec3(p.x, p.y, p.z)
        val n = Vector3f(0f, 0f, p.lift.toFloat()).rotate(rotation(p))
        return Vec3(p.x + n.x, p.y + n.y, p.z + n.z)
    }

    /** Intersect the panel plane. `clamp` keeps drags alive outside the panel. */
    fun intersect(ray: Ray, panel: Panel, clamp: Boolean = false): SurfaceHit? {
        val inv = rotation(panel).conjugate()
        fun local(v: Vec3) = Vector3f(v.x.toFloat(),v.y.toFloat(),v.z.toFloat()).rotate(inv)
        val eye = local(ray.origin.subtract(origin(panel)))
        val dir = local(ray.direction)
        if (abs(dir.z) < 1e-6f) return null
        val t = -eye.z / dir.z
        if (!t.isFinite() || t <= 0) return null
        val lx = (eye.x + dir.x*t).toDouble()
        val ly = (eye.y + dir.y*t).toDouble()
        val c = Chrome(panel.width, panel.height)
        val u = 0.5 + lx / panel.width
        val v = 0.5 - ly / panel.height
        val inside = u in 0.0..1.0 && v in 0.0..1.0
        val su = u.coerceIn(0.0,0.999999)
        val sv = v.coerceIn(0.0,0.999999)
        if (clamp || panel.monitor != null) return if (clamp || inside)
            SurfaceHit(panel,su,sv,t.toDouble(), Region.CONTENT,lx,ly) else null

        // Straddle the visible boundary so a drag can start just inside or outside.
        // Keep the title buttons ahead of the expanded corner targets.
        val bar = if (panel.framed) c.bar else 0.0
        val top = c.halfH + bar
        val margin = c.border * 1.6
        if (abs(lx) > c.halfW + margin || ly < -c.halfH - margin || ly > top + margin) return null
        if (panel.framed && ly > c.halfH) {
            for (i in 0 until Chrome.buttons) {
                val (bx, by) = c.button(i)
                val dx = lx - bx
                val dy = ly - by
                if (dx*dx + dy*dy <= (c.radius*1.6) * (c.radius*1.6))
                    return SurfaceHit(panel, su, sv, t.toDouble(), Region.BUTTON, lx, ly, 0, i)
            }
        }
        val inset = minOf(c.border * 0.45, minOf(c.halfW,c.halfH)*0.05)
        val dx = c.halfW - abs(lx)
        val dy = minOf(top - ly, ly + c.halfH)
        val corner = minOf(c.border * 2, minOf(c.halfW,c.halfH)*0.15)
        var edges = 0
        if (dx <= inset || (dy <= inset && dx <= corner))
            edges = if (lx < 0) Edges.LEFT else Edges.RIGHT
        if (dy <= (if (panel.framed && ly > c.halfH) c.border else inset) || (dx <= inset && dy <= corner))
            edges = edges or (if (ly < 0) Edges.BOTTOM else Edges.TOP)
        val region = when {
            edges != 0 -> Region.EDGE
            inside -> Region.CONTENT
            else -> Region.TITLE
        }
        return SurfaceHit(panel, su, sv, t.toDouble(), region, lx, ly, edges)
    }

    private fun visible(p: Panel) = p.hotbar == null && !p.minimized && p.live

    /** Nearest panel under the cursor: opaque content pixels or frame, not behind blocks. */
    fun pick(x: Double = 0.5, y: Double = 0.5): SurfaceHit? {
        val ray = ray(x,y) ?: return null
        val hit = Desktop.all.asSequence()
            .filter(::visible)
            .mapNotNull { intersect(ray,it) }
            .filter { it.region != Region.CONTENT || it.panel.texture.opaqueAt(it.u,it.v) }
            .minByOrNull { it.distance } ?: return null
        return hit.takeIf { ray.block(it.distance) == null }
    }

    /** Placement, direct control, or a panel nearer than any block under the crosshair. */
    @JvmStatic fun coversOutline(): Boolean =
        Placement.panel != null || Minecraft.getInstance().gui.screen() is InteractionScreen || pick() != null
}

/** Resize fixed-aspect sources about the opposite side or corner in the panel's plane. */
class PanelScale(private val panel: Panel, edges: Int) {
    private val center = Vec3(panel.x, panel.y, panel.z)
    private val width = panel.width.toDouble()
    private val height = panel.height.toDouble()
    private val rotation = Spatial.rotation(panel)
    private val dx = when {
        edges and Edges.LEFT != 0 -> -width
        edges and Edges.RIGHT != 0 -> width
        else -> 0.0
    }
    private val dy = when {
        edges and Edges.BOTTOM != 0 -> -height
        edges and Edges.TOP != 0 -> height
        else -> 0.0
    }

    fun apply(x: Double, y: Double) {
        val scale = 1.0 + (x*dx + y*dy)/(dx*dx + dy*dy)
        if (!scale.isFinite()) return
        val next = (width * scale).coerceAtLeast(0.001).toFloat()
        if (!next.isFinite()) return
        val delta = (next/width - 1) * 0.5
        val shift = Vector3f((dx*delta).toFloat(), (dy*delta).toFloat(), 0f).rotate(rotation)
        if (panel.scaleReference == 0f) panel.scaleReference = width.toFloat()
        panel.width = next
        panel.density = 0.0
        panel.x = center.x + shift.x
        panel.y = center.y + shift.y
        panel.z = center.z + shift.z
    }
}
