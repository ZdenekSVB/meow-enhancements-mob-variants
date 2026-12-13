package dev.meow.variants.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.meow.variants.VariantConfig;
import dev.meow.variants.client.VariantExtras;
import dev.meow.variants.client.compat.CustomModels;
import dev.meow.variants.client.VariantTextures;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every living mob asks for its body texture in this one place, so a single hook covers all of them,
 * vanilla or modded, without touching their own renderers. It only swaps the value, so other mods
 * hooking the same call still run.
 */
@Mixin(LivingEntityRenderer.class)
abstract class VariantTextureMixin<S extends LivingEntityRenderState> {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
        at = @At("TAIL"))
    private void meow_variants$rememberTexture(LivingEntity entity, S state, float delta, CallbackInfo ci) {
        var looks = VariantConfig.looks();
        var custom = CustomModels.mode(((LivingEntityRenderer<?, ?, ?>) (Object) this).getModel());
        boolean drawn = looks.textures && custom != VariantConfig.CustomModels.THEIRS, grown = !state.isBaby;
        state.setData(VariantTextures.TEXTURE, drawn ? VariantTextures.of(entity, state.isBaby) : null);
        // Extras are drawn for the grown-up model only: babies are shaped differently. So are models from other mods.
        var pieces = drawn && grown && looks.pieces && custom == VariantConfig.CustomModels.ALL ? VariantExtras.of(entity) : null;
        state.setData(VariantExtras.EXTRAS, pieces);
        state.setData(VariantExtras.ITEMS, VariantExtras.items(entity, pieces));
        state.setData(VariantTextures.GLOW, drawn && grown && looks.glow ? VariantTextures.glow(entity) : null);
    }

    @ModifyExpressionValue(method = "getRenderType", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;getTextureLocation(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)Lnet/minecraft/resources/Identifier;"))
    private Identifier meow_variants$wearVariant(Identifier original, @Local(argsOnly = true) S state) {
        var texture = state.getData(VariantTextures.TEXTURE);
        return texture == null ? original : texture;
    }
}
