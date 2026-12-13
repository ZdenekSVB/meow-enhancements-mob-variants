package dev.meow.variants.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.ArmedModel;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;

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
        var items = state.getData(VariantExtras.ITEMS);
        int item = 0;
        for (var piece : pieces) {
            int first = item;
            item += piece.items().size();
            var path = bones(root, piece.bone());
            if (path == null) continue;
            poseStack.pushPose();
            root.translateAndRotate(poseStack);
            for (var bone : path) bone.translateAndRotate(poseStack);
            if (piece.turned()) turn(poseStack, piece);
            if (piece.motion() != VariantExtras.Motion.NONE) move(poseStack, piece, time);
            for (var boxes : piece.boxes())
                collector.submitModelPart(boxes.part(), poseStack, boxes.sheet() == null ? type : RenderTypes.entityCutout(boxes.sheet()),
                    boxes.glow() ? GLOW_LIGHT : lightCoords, overlay, null, boxes.color(), state.outlineColor);
            for (int i = 0; items != null && i < piece.items().size(); i++) {
                var spot = piece.items().get(i);
                if (spot.hand() != null) continue;
                poseStack.pushPose();
                poseStack.translate(spot.x() / 16, spot.y() / 16, spot.z() / 16);
                poseStack.rotate(new Quaternionf().rotationZYX(spot.rotZ(), spot.rotY(), spot.rotX()));
                poseStack.scale(spot.scale(), spot.scale(), spot.scale());
                items.get(first + i).submit(poseStack, collector, lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
                poseStack.popPose();
            }
            poseStack.popPose();
        }
        if (items != null) hands(poseStack, collector, lightCoords, state, pieces, items);
    }

    /**
     * The parts from the root down to the bone ({@code head}, or {@code main/body} for models of other mods that nest
     * their parts), or null when the model has no such part or one of them is hidden.
     */
    private static java.util.List<net.minecraft.client.model.geom.ModelPart> bones(net.minecraft.client.model.geom.ModelPart root, String bone) {
        var path = new java.util.ArrayList<net.minecraft.client.model.geom.ModelPart>(2);
        var part = root;
        for (var name : bone.split("/")) {
            if (!part.hasChild(name)) return null;
            part = part.getChild(name);
            if (!part.visible) return null;
            path.add(part);
        }
        return path;
    }

    /** Items held like a sword, the way vanilla draws them, in a hand that holds nothing else. */
    private void hands(PoseStack poseStack, SubmitNodeCollector collector, int lightCoords, S state, java.util.List<VariantExtras.Piece> pieces,
                       java.util.List<net.minecraft.client.renderer.item.ItemStackRenderState> items) {
        if (!(getParentModel() instanceof ArmedModel<?> armed) || !(state instanceof ArmedEntityRenderState arms)) return;
        int index = 0;
        for (var piece : pieces)
            for (var spot : piece.items()) {
                var item = items.get(index++);
                if (spot.hand() == null) continue;
                var held = spot.hand() == HumanoidArm.LEFT ? arms.leftHandItemState : arms.rightHandItemState;
                if (!held.isEmpty()) continue;
                poseStack.pushPose();
                @SuppressWarnings("unchecked") var model = (ArmedModel<S>) armed;
                model.translateToHand(state, spot.hand(), poseStack);
                poseStack.rotate(Axis.XP.rotationDegrees(-90));
                poseStack.rotate(Axis.YP.rotationDegrees(180));
                poseStack.translate((spot.hand() == HumanoidArm.LEFT ? -1 : 1) / 16F, 2 / 16F, -10 / 16F);
                item.submit(poseStack, collector, lightCoords, OverlayTexture.NO_OVERLAY, state.outlineColor);
                poseStack.popPose();
            }
    }

    /** Turns the piece round its pivot, in the same order as a vanilla model part (z, then y, then x). */
    private static void turn(PoseStack poseStack, VariantExtras.Piece piece) {
        float x = piece.pivotX() / 16, y = piece.pivotY() / 16, z = piece.pivotZ() / 16;
        poseStack.translate(x, y, z);
        poseStack.rotate(new Quaternionf().rotationZYX(piece.rotZ(), piece.rotY(), piece.rotX()));
        poseStack.translate(-x, -y, -z);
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
