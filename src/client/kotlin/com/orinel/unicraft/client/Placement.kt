package com.orinel.unicraft.client

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.Direction
import kotlin.math.pow

/** Preview while normal movement and mouse look remain active. */
object Placement {
    private class Preview(val panel: Panel, val fresh: Boolean) {
        val saved = panel.layout()
        var snap = false
        var distance = 3.0
        var yaw = 0f
        var tilt = 0f
    }
    private var active: Preview? = null
    val panel get() = active?.panel

    fun start(p: Panel, fresh: Boolean) {
        active = Preview(p,fresh)
        Minecraft.getInstance().gui.setScreen(null)
        hint("Click place  ·  Right-click snap  ·  Scroll depth  ·  Esc cancel")
    }

    fun hint(message: String) = Minecraft.getInstance().gui.hud.setOverlayMessage(text(message),false)

    fun finish(apply: Boolean) {
        val preview = active ?: return
        val p = preview.panel
        active = null
        if (apply && p in Desktop.panels) Layouts.save()
        else if (preview.fresh) {
            Desktop.panels.remove(p)
            p.detach()
        } else p.restore(preview.saved)
        hint("")
    }

    fun tick(mc: Minecraft) {
        if (active != null && (mc.gui.screen() != null || !mc.isWindowActive || mc.player == null))
            finish(false)
    }

    fun update(state: CameraRenderState) {
        val preview = active ?: return
        val ray = Spatial.ray() ?: return
        val block = if (preview.snap) ray.block(128.0) else null
        val face = block?.direction
        val pos = if (block == null) ray.point(preview.distance)
            else block.location.add(face!!.stepX*0.012,face.stepY*0.012,face.stepZ*0.012)
        with(preview.panel) {
            x = pos.x; y = pos.y; z = pos.z
            yaw = preview.yaw + when (face) {
                Direction.NORTH -> 180f
                Direction.SOUTH -> 0f
                Direction.WEST -> -90f
                Direction.EAST -> 90f
                else -> 180f-state.yRot
            }
            pitch = preview.tilt + when(face) {
                Direction.UP -> -90f
                Direction.DOWN -> 90f
                null -> -state.xRot
                else -> 0f
            }
        }
    }

    @JvmStatic fun click(button: Int): Boolean {
        val p = active ?: return false
        when (button) {
            1 -> finish(true)
            3 -> {
                p.snap = !p.snap
                hint(if (p.snap) "Snap to block face" else "Free placement")
            }
            else -> return false
        }
        return true
    }

    @JvmStatic fun wheel(delta: Double): Boolean {
        val p = active ?: return false
        val mc = Minecraft.getInstance()
        if (mc.hasShiftDown()) p.panel.scaleBy(delta)
        else p.distance = (p.distance*1.12.pow(delta)).coerceIn(0.1, 30000000.0)
        return true
    }

    @JvmStatic fun key(event: KeyEvent, repeat: Boolean): Boolean {
        val mc = Minecraft.getInstance()
        if (mc.gui.screen() != null || mc.level == null || !mc.isWindowActive) return false
        if (event.key() == InputConstants.KEY_I && event.hasControlDown()) {
            if (!repeat && active == null) {
                val hit = Spatial.pick()
                if (hit != null) InteractionScreen.request(hit.panel)
                else hint("Aim at a live window")
            }
            return true
        }
        val p = active ?: return false
        val step = if (event.hasShiftDown()) 1f else 5f
        when {
            event.isEscape -> finish(false)
            event.isConfirmation -> finish(true)
            event.isLeft -> p.yaw -= step
            event.isRight -> p.yaw += step
            event.isUp -> p.tilt -= step
            event.isDown -> p.tilt += step
            event.key() == InputConstants.KEY_Z -> p.panel.roll -= step
            event.key() == InputConstants.KEY_X -> p.panel.roll += step
            else -> return false
        }
        return true
    }
}
