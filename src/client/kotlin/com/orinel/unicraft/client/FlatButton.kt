package com.orinel.unicraft.client

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.network.chat.Component

/**
 * Unicraft's flat, dark button: no stone texture, a subtle hover, a teal accent for the
 * selected tab or primary action. Rows draw their own icon and text over an empty label.
 */
class FlatButton(x: Int, y: Int, width: Int, height: Int, message: Component, onPress: OnPress,
                 private val style: Style = Style.NORMAL)
    : Button(x, y, width, height, message, onPress, DEFAULT_NARRATION) {
    enum class Style { NORMAL, SELECTED, PRIMARY, ROW, ROW_SELECTED, DANGER }

    override fun extractContents(g: GuiGraphicsExtractor) {
        val hover = (isHovered || isFocused) && active
        val fill = when {
            style == Style.SELECTED -> 0xff1d4a49
            style == Style.ROW_SELECTED -> if (hover) 0xff2a4152 else 0xff223747
            style == Style.PRIMARY -> if (hover) 0xff2b8f84 else 0xff237a71
            style == Style.DANGER && hover -> 0xff6b2a2a
            !active -> 0x801a222c
            hover -> 0xff2a3a4d
            style == Style.ROW || style == Style.ROW_SELECTED -> 0xff19232e
            else -> 0xff1f2b38
        }.toInt()
        g.fill(x, y, x + width, y + height, fill)
        if (style == Style.SELECTED) g.fill(x, y + height - 1, x + width, y + height, 0xff63e3cc.toInt())
        else if (hover) g.fill(x, y + height - 1, x + width, y + height, 0x5563e3cc)
        val font = Minecraft.getInstance().font
        val label = message.string
        if (label.isEmpty()) return
        val color = when {
            !active && style != Style.SELECTED -> 0xff6c7a88
            style == Style.SELECTED -> 0xff63e3cc
            else -> 0xffe6edf3
        }.toInt()
        val shown = if (font.width(label) <= width - 6) label else font.plainSubstrByWidth(label, width - 12) + "…"
        g.centeredText(font, shown, x + width / 2, y + (height - 8) / 2, color)
    }
}
