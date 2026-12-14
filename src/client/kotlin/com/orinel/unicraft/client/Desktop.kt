package com.orinel.unicraft.client

import com.google.gson.Gson

data class Source(val id: Int, val pid: Int, val app: String, val title: String, val width: Int, val height: Int) {
    val label get() = (if (title.isBlank()) "$app #$id" else "$app  /  $title")
        .filterNot { it.isISOControl() || it == '§' || it.category == CharCategory.FORMAT }.take(160)
}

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
    val texture = WindowTexture(slot)
    var source: Source? = null
        private set

    fun layout() = Layout(x,y,z,yaw,pitch,width,limit,fps,roll)

    fun place(player: net.minecraft.client.player.LocalPlayer) {
        val center = player.eyePosition.add(player.lookAngle.scale(3.0))
        x = center.x
        y = center.y
        z = center.z
        yaw = (180f - player.yRot) % 360f
        pitch = -player.xRot
    }

    fun restore(saved: Layout) {
        x = saved.x
        y = saved.y
        z = saved.z
        width = saved.width
        yaw = saved.yaw
        pitch = saved.pitch
        roll = saved.roll
    }

    fun scaleBy(delta: Double) {
        val next = (width * Math.pow(1.1,delta)).toFloat()
        if (next.isFinite()) width = next.coerceAtLeast(0.001f)
    }

    fun attach(next: Source): Boolean {
        if (NativeBridge.open(slot, next.id, next.pid, limit, fps) != 1) return false
        texture.close()
        source = next
        return true
    }

    fun detach() {
        NativeBridge.close(slot)
        texture.close()
        source = null
    }
}

object Desktop {
    val limits = listOf(640, 960, 1280, 1920, 2560, 3840)
    val rates = listOf(5, 10, 15, 24, 30, 45, 60)
    val panels = mutableListOf<Panel>()
    val json = Gson()

    fun clear() {
        Placement.finish(false)
        panels.forEach { it.detach() }
        panels.clear()
        WindowRenderer.clear()
        NativeBridge.stop()
    }
}
