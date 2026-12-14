package com.orinel.unicraft.client.mixin;

import com.orinel.unicraft.client.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.input.*;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
abstract class ProjectionHook {
    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"), index = 0)
    private Matrix4f unicraft$projection(Matrix4f projection) {
        Spatial.projection(projection);
        return projection;
    }

    // Desktop mode hides the world and HUD: skip level extraction and rendering entirely.
    @Inject(method = "extract", at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.PUTFIELD,
        target = "Lnet/minecraft/client/renderer/state/GameRenderState;shouldRenderLevel:Z", shift = At.Shift.AFTER))
    private void unicraft$desktop(net.minecraft.client.DeltaTracker tracker, boolean advance, CallbackInfo ci) {
        if (DesktopMode.getActive()) ((GameRenderer) (Object) this).gameRenderState().shouldRenderLevel = false;
    }

    // Block outlines would otherwise draw over window pixels that sit in front of the targeted block.
    @Inject(method = "shouldRenderBlockOutline", at = @At("HEAD"), cancellable = true)
    private void unicraft$outline(CallbackInfoReturnable<Boolean> cir) {
        if (Spatial.coversOutline()) cir.setReturnValue(false);
    }
}

@Mixin(KeyboardHandler.class)
abstract class PlacementKeys {
    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void unicraft$text(long handle, CharacterEvent event, CallbackInfo ci) {
        if (handle == Minecraft.getInstance().getWindow().handle() && Crosshair.text(event)) ci.cancel();
    }

    @ModifyExpressionValue(method = "keyPress", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/Gui;screen()Lnet/minecraft/client/gui/screens/Screen;"))
    private Screen unicraft$keyScreen(Screen screen) {
        return screen instanceof InteractionScreen window && !window.getKeyboardCaptured() ? null : screen;
    }

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void unicraft$key(long handle, int action, KeyEvent event, CallbackInfo ci) {
        if (handle != Minecraft.getInstance().getWindow().handle()) return;
        // Desktop exit is checked before any screen can consume the key.
        if (DesktopMode.preKey(event, action)) { ci.cancel(); return; }
        if (Minecraft.getInstance().gui.screen() instanceof InteractionScreen control
            && control.shortcut(event, action)) {
            ci.cancel();
            return;
        }
        if (Crosshair.key(event, action)) { ci.cancel(); return; }
        if (action != 0 && Placement.key(event, action != 1)) ci.cancel();
    }
}

// Keep the real screen for cursor dispatch. Only the keyboard gates see through it.
@Mixin(Minecraft.class)
abstract class PointerKeybinds {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", ordinal = 1,
        target = "Lnet/minecraft/client/gui/Gui;screen()Lnet/minecraft/client/gui/screens/Screen;"))
    private Screen unicraft$gameKeys(Screen screen) {
        return screen instanceof InteractionScreen window && !window.getKeyboardCaptured() ? null : screen;
    }
}

@Mixin(Gui.class)
abstract class PointerCommands {
    @Inject(method = "setScreen", at = @At("HEAD"))
    private void unicraft$leave(Screen next, CallbackInfo ci) {
        if (next != null) Crosshair.reset();
    }

    @ModifyExpressionValue(method = "handleKeybinds", at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETFIELD,
        target = "Lnet/minecraft/client/gui/Gui;screen:Lnet/minecraft/client/gui/screens/Screen;"))
    private Screen unicraft$commands(Screen screen) {
        return screen instanceof InteractionScreen window && !window.getKeyboardCaptured() ? null : screen;
    }
}

@Mixin(MouseHandler.class)
abstract class PlacementMouse {
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void unicraft$button(long handle, MouseButtonInfo button, int action, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (handle != mc.getWindow().handle()) return;
        // A second button must not replace or clear vanilla's active drag button.
        if (mc.gui.screen() instanceof InteractionScreen control && control.blocksButton(button.button())) {
            ci.cancel();
            return;
        }
        if (action == 1 && mc.gui.screen() == null
            && mc.gui.overlay() == null && mc.isWindowActive()
            && Placement.click(button.button())) { ci.cancel(); return; }
        if (Crosshair.button(button,action)) ci.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void unicraft$wheel(long handle, double x, double y, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (handle == mc.getWindow().handle() && mc.gui.screen() == null
            && mc.gui.overlay() == null && mc.isWindowActive() && (Placement.wheel(y) || Crosshair.scroll(x,y))) ci.cancel();
    }
}

@Mixin(Hud.class)
abstract class FocusCursor {
    @Inject(method = "extractItemHotbar", at = @At("TAIL"))
    private void unicraft$slots(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        PanelHotbar.draw(graphics);
        Crosshair.indicator(graphics);
    }

    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
    private void unicraft$cursor(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        var screen = Minecraft.getInstance().gui.screen();
        if (screen instanceof InteractionScreen || screen instanceof DesktopScreen) ci.cancel();
    }
}
