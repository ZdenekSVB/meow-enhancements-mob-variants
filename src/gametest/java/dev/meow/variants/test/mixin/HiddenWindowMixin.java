package dev.meow.variants.test.mixin;

import com.mojang.blaze3d.platform.Window;
import org.lwjgl.sdl.SDLVideo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The client test runs in a hidden window, so it never covers the user's screen or takes focus. */
@Mixin(Window.class)
abstract class HiddenWindowMixin {
    @ModifyArg(method = "createWindow", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/device/GpuBackend;createWindow(Ljava/lang/String;IIJ)J"), index = 3)
    private long meow_variants_test$hidden(long flags) {
        return flags | SDLVideo.SDL_WINDOW_HIDDEN;
    }

    /** Since MC 26.4 the window is created hidden and shown once loading starts: the test keeps it hidden. */
    @Inject(method = "show", at = @At("HEAD"), cancellable = true)
    private void meow_variants_test$stayHidden(CallbackInfo ci) {
        ci.cancel();
    }
}
