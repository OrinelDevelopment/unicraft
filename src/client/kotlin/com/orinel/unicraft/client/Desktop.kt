package com.orinel.unicraft.client

import com.google.gson.Gson
import kotlin.math.atan2
import kotlin.math.sqrt

class Panel(val slot: Int) {
    var x = 0.0
    var y = 100.0
    var z = 0.0
    var yaw = 0f
    var pitch = 0f
    var roll = 0f
    var width = 2f
    var limit = 1280
    var fps = 30
    /** Hidden in the world; the native window is minimized when it is a window source. */
    var minimized = false
    var resizeOverride: Boolean? = null
    val nativeResize get() = kind.resizable && (resizeOverride ?: Settings.current.nativeResize)
    var scaleReference = 0f
    var hotbar: Int? = null
    /** Larger is in front. Coplanar panels are offset along their normal by rank. */
    var order = 0
    var framed = Settings.current.frames
    /** Native points per block. Keeps texel density when the native window is resized. */
    var density = 0.0
    var ref: SourceRef? = null
    /** Monitor panels take their transform from a block and are not saved in layouts. */
    var monitor: net.minecraft.core.BlockPos? = null
    val texture = WindowTexture(slot)
    var source: Source? = null
        private set
    /** Last native bounds (points) for resize anchoring. */
    var native = DoubleArray(4)
        private set
    /** Offset along the normal from stacking order; shared by rendering and hit tests. */
    var lift = 0.0
    /** Adaptive quality currently applied to the stream. */
    internal var tuned = 0L

    val kind get() = source?.type ?: ref?.type ?: SourceKind.WINDOW
    val live get() = source != null && NativeBridge.status(slot) == 1 && texture.ready
    val height get() = width / texture.aspect

    fun layout() = Layout(x,y,z,yaw,pitch,width,limit,fps,roll,ref?.kind,ref?.key,minimized,order,!framed,density,hotbar,resizeOverride,scaleReference)

    fun place(player: net.minecraft.client.player.LocalPlayer) {
        val center = player.eyePosition.add(player.lookAngle.scale(3.0))
        x = center.x
        y = center.y
        z = center.z
        face(player.eyePosition)
    }

    /** Turn the front (+Z local) toward a point and clear roll. */
    fun face(eye: net.minecraft.world.phys.Vec3) {
        val dx = eye.x - x
        val dy = eye.y - y
        val dz = eye.z - z
        if (dx*dx + dz*dz < 1e-8 && dy*dy < 1e-8) return
        yaw = Math.toDegrees(atan2(dx, dz)).toFloat()
        pitch = -Math.toDegrees(atan2(dy, sqrt(dx*dx + dz*dz))).toFloat()
        roll = 0f
    }

    fun restore(saved: Layout) {
        x = saved.x
        y = saved.y
        z = saved.z
        width = saved.width
        yaw = saved.yaw
        pitch = saved.pitch
        roll = saved.roll
        hotbar = saved.hotbar
        density = saved.density
        order = saved.order
    }

    fun scaleBy(delta: Double) {
        val next = (width * Math.pow(1.1,delta)).toFloat()
        if (next.isFinite()) width = next.coerceAtLeast(0.001f)
        density = 0.0
    }

    fun attach(next: Source): Boolean {
        val cap = Settings.current
        val edge = minOf(limit, cap.maxEdge).coerceAtLeast(320)
        val rate = minOf(fps, cap.maxFps)
        val opened = if (next.type == SourceKind.VM) Vms.frames(next.vm!!)?.let { NativeBridge.openShared(slot, it, rate) }
            else NativeBridge.open(slot, next.type.native, next.id, next.pid, edge, rate)
        if (opened != 1) return false
        texture.close()
        scaleReference = 0f
        source = next
        ref = next.ref()
        tuned = 0
        density = 0.0
        native = DoubleArray(4)
        return true
    }

    fun detach() {
        Crosshair.detach(this)
        if (InteractionScreen.active?.panel === this) InteractionScreen.active?.onClose()
        NativeBridge.close(slot)
        texture.close()
        source = null
    }

    /**
     * Follow native size changes. With a known density the world size tracks the native
     * window (constant texel size); `edges` keeps the opposite world edges fixed.
     */
    fun syncNative(edges: Int = 0) {
        if (source == null) return
        val next = NativeBridge.bounds(slot) ?: return
        if (next[2] <= 0 || next[3] <= 0) return
        val old = native
        native = next
        if (density <= 0.0) { density = next[2] / width; return }
        if (old[2] <= 0 || (old[2] == next[2] && old[3] == next[3])) return
        val oldW = width.toDouble()
        val oldH = oldW * old[3] / old[2]
        val newW = next[2] / density
        val newH = newW * next[3] / next[2]
        width = newW.toFloat()
        // Shift the center in panel space so the anchored edges stay put.
        val sx = if (edges and 1 != 0) -(newW - oldW) / 2 else (newW - oldW) / 2
        val sy = if (edges and 2 != 0) (newH - oldH) / 2 else -(newH - oldH) / 2
        val shift = org.joml.Vector3f(sx.toFloat(), sy.toFloat(), 0f).rotate(Spatial.rotation(this))
        x += shift.x
        y += shift.y
        z += shift.z
    }

    fun raise() {
        order = Desktop.nextOrder()
        if (kind.manageable) NativeBridge.manage(slot, WindowOp.RAISE.code, 0.0, 0.0, 0)
    }
}

object Desktop {
    const val SLOTS = 16
    val limits = listOf(640, 960, 1280, 1920, 2560, 3840, 5120, 7680)
    val rates = listOf(5, 10, 15, 24, 30, 45, 60, 120)
    /** Free-standing panels of this world and dimension (saved in layouts). */
    val panels = mutableListOf<Panel>()
    /** Panels bound to monitor blocks (saved in the world by their block entities). */
    val monitors = mutableMapOf<net.minecraft.core.BlockPos, Panel>()
    val json = Gson()
    private var orders = 0

    val all get() = panels + monitors.values
    val streams get() = all.count { it.source != null }

    fun nextOrder() = ++orders

    fun freeSlot(): Int? = (0 until SLOTS).firstOrNull { slot -> all.none { it.slot == slot } }

    fun canStream() = streams < Settings.current.streams

    fun restoreOrders() { orders = all.maxOfOrNull { it.order } ?: 0 }

    fun clear() {
        Crosshair.reset()
        Placement.finish(false)
        DesktopMode.exit()
        all.forEach { it.detach() }
        panels.clear()
        monitors.clear()
        WindowRenderer.clear()
        NativeBridge.stop()
    }
}
