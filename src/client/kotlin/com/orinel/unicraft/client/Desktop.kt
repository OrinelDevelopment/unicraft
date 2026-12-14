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
    var width = 2f
    var limit = 1280
    var fps = 30
    val texture = WindowTexture(slot)
    var source: Source? = null
        private set

    fun layout() = Layout(x,y,z,yaw,pitch,width,limit,fps)

    fun place(player: net.minecraft.client.player.LocalPlayer) {
        val center = player.eyePosition.add(player.lookAngle.scale(3.0))
        x = center.x
        y = center.y
        z = center.z
        yaw = (180f - player.yRot) % 360f
        pitch = -player.xRot
    }

    fun placeNew(player: net.minecraft.client.player.LocalPlayer) {
        place(player)
        val centerX = x
        val centerZ = z
        val angle = Math.toRadians(yaw.toDouble())
        for (offset in listOf(0, 1, -1, 2, -2, 3)) {
            x = centerX + kotlin.math.cos(angle) * offset * 2.15
            z = centerZ - kotlin.math.sin(angle) * offset * 2.15
            if (Desktop.panels.none {
                kotlin.math.abs(it.x-x) < 0.1 && kotlin.math.abs(it.y-y) < 0.1 && kotlin.math.abs(it.z-z) < 0.1
            }) break
        }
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
        panels.forEach { it.detach() }
        panels.clear()
        WindowRenderer.clear()
        NativeBridge.stop()
    }
}
