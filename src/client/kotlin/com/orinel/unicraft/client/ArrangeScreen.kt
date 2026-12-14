package com.orinel.unicraft.client

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import org.joml.Vector3f
import java.util.Locale
import kotlin.math.abs

// Move in the camera plane at the panel's depth. All changes remain local until Enter.
class ArrangeScreen(private val panel: Panel) : Screen(text("Arrange panel")) {
    private val saved = panel.layout()
    private var applied = false

    override fun isPauseScreen() = false
    override fun extractBackground(graphics: GuiGraphicsExtractor) {}
    override fun tick() {
        if (panel !in Desktop.panels) onClose()
    }

    override fun removed() {
        if (!applied) {
            panel.x = saved.x
            panel.y = saved.y
            panel.z = saved.z
            panel.width = saved.width
            panel.yaw = saved.yaw
            panel.pitch = saved.pitch
        }
    }

    override fun onClose() {
        if (panel in Desktop.panels && minecraft.level != null) minecraft.gui.setScreen(DeskScreen(panel))
        else super.onClose()
    }

    private fun move(dx: Double, dy: Double, dz: Double) {
        val state = WindowRenderer.camera ?: return
        val shift = Vector3f(dx.toFloat(),dy.toFloat(),dz.toFloat()).rotate(state.orientation)
        panel.x += shift.x
        panel.y += shift.y
        panel.z += shift.z
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (event.isRightMouse) {
            panel.yaw = (panel.yaw+dx.toFloat()) % 360f
            panel.pitch = (panel.pitch+dy.toFloat()).coerceIn(-90f,90f)
        } else if (event.isLeftMouse) {
            val state = WindowRenderer.camera ?: return true
            val offset = Vector3f((panel.x-state.pos.x).toFloat(),(panel.y-state.pos.y).toFloat(),
                (panel.z-state.pos.z).toFloat()).rotate(state.orientation.conjugate(org.joml.Quaternionf()))
            val scale = 2 * maxOf(0.25f,-offset.z) * 1.0 / (abs(state.projectionMatrix.m11()).coerceAtLeast(0.01f) * height)
            move(dx*scale,-dy*scale,0.0)
        }
        return true
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean) = true
    override fun mouseScrolled(x: Double, y: Double, scrollX: Double, scrollY: Double): Boolean {
        panel.width = (panel.width+scrollY.toFloat()*0.1f).coerceIn(0.25f,16f)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        when {
            event.isConfirmation && panel in Desktop.panels -> {
                applied = true
                Layouts.save()
                onClose()
            }
            event.isEscape -> onClose()
            event.isUp -> move(0.0,0.0,-0.1)
            event.isDown -> move(0.0,0.0,0.1)
            event.isLeft -> move(-0.1,0.0,0.0)
            event.isRight -> move(0.1,0.0,0.0)
        }
        return true
    }

    override fun extractRenderState(g: GuiGraphicsExtractor) {
        g.fill(0,0,width,23,0xea111924.toInt())
        g.centeredText(font,"Arrange   /   %.2f blocks   /   %.0f° turn   /   %.0f° tilt"
            .format(Locale.ROOT,panel.width,panel.yaw,panel.pitch),width/2,8,0xff63e3cc.toInt())
        g.fill(0,height-39,width,height,0xea111924.toInt())
        g.centeredText(font,"Drag to move   /   Right-drag to rotate   /   Scroll to size",width/2,height-30,-1)
        g.centeredText(font,"Up & down for depth   /   Enter saves   /   Esc cancels",width/2,height-16,-1)
    }
}
