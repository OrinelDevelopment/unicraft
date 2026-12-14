package com.orinel.unicraft.client.mixin;

import com.orinel.unicraft.client.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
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

    // Block outlines would otherwise draw over window pixels that sit in front of the targeted block.
    @Inject(method = "shouldRenderBlockOutline", at = @At("HEAD"), cancellable = true)
    private void unicraft$outline(CallbackInfoReturnable<Boolean> cir) {
        if (Spatial.coversOutline()) cir.setReturnValue(false);
    }
}

@Mixin(KeyboardHandler.class)
abstract class PlacementKeys {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void unicraft$key(long handle, int action, KeyEvent event, CallbackInfo ci) {
        if (action != 0 && handle == Minecraft.getInstance().getWindow().handle()
            && Placement.key(event, action != 1)) ci.cancel();
    }
}

@Mixin(MouseHandler.class)
abstract class PlacementMouse {
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void unicraft$button(long handle, MouseButtonInfo button, int action, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (action == 1 && handle == mc.getWindow().handle() && mc.gui.screen() == null
            && mc.isWindowActive() && Placement.click(button.button())) ci.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void unicraft$wheel(long handle, double x, double y, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (handle == mc.getWindow().handle() && mc.gui.screen() == null
            && mc.isWindowActive() && Placement.wheel(y)) ci.cancel();
    }
}

@Mixin(Hud.class)
abstract class FocusCursor {
    @Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
    private void unicraft$cursor(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (Minecraft.getInstance().gui.screen() instanceof InteractionScreen) ci.cancel();
    }
}
