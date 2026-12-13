package dev.meow.variants.test.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Never grab the user's mouse during the client test. */
@Mixin(MouseHandler.class)
abstract class TestMouseMixin {
    @Inject(method = "grabMouse", at = @At("HEAD"), cancellable = true)
    private void meow_variants_test$ignoreGrab(CallbackInfo ci) {
        ci.cancel();
    }
}
