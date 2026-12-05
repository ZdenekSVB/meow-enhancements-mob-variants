package dev.meow.variants.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;

/**
 * Draws a look's extras on the mob, each piece moved and turned with the model part it is pinned to, so
 * they follow the head, arms and legs. Added to every living renderer through Fabric's layer event; it does
 * nothing for a mob whose look has no extras.
 */
final class ExtrasLayer<S extends LivingEntityRenderState, M extends EntityModel<S>> extends RenderLayer<S, M> {
    ExtrasLayer(RenderLayerParent<S, M> parent) {
        super(parent);
    }

    @Override
    public void submit(PoseStack poseStack, SubmitNodeCollector collector, int lightCoords, S state, float yRot, float xRot) {
        var pieces = state.getData(VariantExtras.EXTRAS);
        if (pieces == null || state.isInvisible) return;
        var root = getParentModel().root();
        int overlay = LivingEntityRenderer.getOverlayCoords(state, 0.0F);
        var type = RenderTypes.entityCutout(VariantExtras.TEXTURE);
        for (var piece : pieces) {
            if (!root.hasChild(piece.bone())) continue;
            var bone = root.getChild(piece.bone());
            if (!bone.visible) continue;
            poseStack.pushPose();
            root.translateAndRotate(poseStack);
            bone.translateAndRotate(poseStack);
            collector.submitModelPart(piece.part(), poseStack, type, lightCoords, overlay, null, piece.color(), state.outlineColor);
            poseStack.popPose();
        }
    }
}
