package dev.meow.variants.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;

/**
 * Draws what a look adds to the mob: the parts that stick out, pinned to the vanilla model's own head, body,
 * arms and legs (some sway or pulse, some glow), and the glowing pixels of its texture. Added to every living
 * renderer through Fabric's layer event; it does nothing for a mob whose look has neither.
 */
final class ExtrasLayer<S extends LivingEntityRenderState, M extends EntityModel<S>> extends RenderLayer<S, M> {
    /** Full light: what glows is as bright in a cave as in the sun. */
    private static final int GLOW_LIGHT = 0xF000F0;

    ExtrasLayer(RenderLayerParent<S, M> parent) {
        super(parent);
    }

    @Override
    public void submit(PoseStack poseStack, SubmitNodeCollector collector, int lightCoords, S state, float yRot, float xRot) {
        if (state.isInvisible) return;
        var glow = state.getData(VariantTextures.GLOW);
        if (glow != null)
            collector.order(1).submitModel(getParentModel(), state, poseStack, RenderTypes.eyes(glow), lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
        var pieces = state.getData(VariantExtras.EXTRAS);
        if (pieces == null) return;
        var root = getParentModel().root();
        int overlay = LivingEntityRenderer.getOverlayCoords(state, 0.0F);
        var type = RenderTypes.entityCutout(VariantExtras.TEXTURE);
        float time = state.ageInTicks;
        for (var piece : pieces) {
            if (!root.hasChild(piece.bone())) continue;
            var bone = root.getChild(piece.bone());
            if (!bone.visible) continue;
            poseStack.pushPose();
            root.translateAndRotate(poseStack);
            bone.translateAndRotate(poseStack);
            if (piece.motion() != VariantExtras.Motion.NONE) move(poseStack, piece, time);
            for (var boxes : piece.boxes())
                collector.submitModelPart(boxes.part(), poseStack, type, boxes.glow() ? GLOW_LIGHT : lightCoords, overlay, null, boxes.color(), state.outlineColor);
            poseStack.popPose();
        }
    }

    /** Sways a little round the piece's pivot, or swells and shrinks a little there. */
    private static void move(PoseStack poseStack, VariantExtras.Piece piece, float time) {
        float x = piece.pivotX() / 16, y = piece.pivotY() / 16, z = piece.pivotZ() / 16;
        poseStack.translate(x, y, z);
        if (piece.motion() == VariantExtras.Motion.SWAY) {
            poseStack.rotate(Axis.ZP.rotation(Mth.sin(time * 0.1F + piece.phase()) * 0.07F));
            poseStack.rotate(Axis.XP.rotation(Mth.sin(time * 0.077F + piece.phase()) * 0.05F));
        } else {
            float scale = 1 + Mth.sin(time * 0.16F + piece.phase()) * 0.05F;
            poseStack.scale(scale, scale, scale);
        }
        poseStack.translate(-x, -y, -z);
    }
}
