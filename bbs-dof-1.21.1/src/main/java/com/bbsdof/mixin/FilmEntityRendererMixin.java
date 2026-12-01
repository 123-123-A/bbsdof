package com.bbsdof.mixin;

import com.bbsdof.client.DofState;
import mchorse.bbs_mod.film.FilmControllerContext;
import mchorse.bbs_mod.film.FilmEntityRenderer;
import mchorse.bbs_mod.forms.FormUtils;
import mchorse.bbs_mod.forms.FormUtilsClient;
import mchorse.bbs_mod.forms.entities.IEntity;
import mchorse.bbs_mod.forms.renderers.FormRenderer;
import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records where the replay the lens is following is drawn.
 *
 * <p>The film already interpolates every actor between its keyframes right
 * before drawing it, so that is the one place where the on-screen position is
 * exact — including the motion in between keys. Picking the replay out by its
 * stable id means the lens keeps its subject when the replay list is reordered
 * or the label changes.</p>
 */
@Mixin(FilmEntityRenderer.class)
public class FilmEntityRendererMixin
{
    @Inject(method = "renderEntity", at = @At("HEAD"))
    private static void bbsdof$captureEntity(FilmControllerContext context, CallbackInfo info)
    {
        if (context == null || context.replay == null || context.entity == null)
        {
            return;
        }

        IEntity entity = context.entity;
        float transition = context.transition;
        double x = entity.getPrevX() + (entity.getX() - entity.getPrevX()) * transition;
        double y = entity.getPrevY() + (entity.getY() - entity.getPrevY()) * transition;
        double z = entity.getPrevZ() + (entity.getZ() - entity.getPrevZ()) * transition;

        /* Acting models walk away from the replay's own position: the pose moves
         * the anchor bone, and transform keyframes move the form. The shadow
         * follows that motion, and the lens has to follow it too, or it stays on
         * the spot the actor started from while the model is elsewhere. */
        Vector3f offset = bbsdof$modelOffset(entity, transition);

        if (offset != null)
        {
            x += offset.x;
            y += offset.y;
            z += offset.z;
        }

        DofState.captureEntity(context.replay.getId(), x, y, z);
    }

    /**
     * How far the model is drawn from the replay's position, in world space:
     * the form's own transform keyframes plus the anchor bone's root motion
     * (what makes an acting model leave its mark behind). Null when nothing
     * shifts the model.
     */
    private static Vector3f bbsdof$modelOffset(IEntity entity, float transition)
    {
        if (entity.getForm() == null)
        {
            return null;
        }

        FormRenderer renderer = FormUtilsClient.getRenderer(FormUtils.getRoot(entity.getForm()));

        if (renderer == null)
        {
            return null;
        }

        Vector3f offset = renderer.getShadowDisplacement(entity, transition);

        if (offset == null || offset.lengthSquared() < 1.0E-6F)
        {
            return null;
        }

        /* The displacement is form-local; BBS maps it with the render target,
         * whose only rotation for an ordinary actor is the body yaw. */
        float bodyYaw = entity.getPrevBodyYaw() + (entity.getBodyYaw() - entity.getPrevBodyYaw()) * transition;

        new Matrix3f().rotateY((float) Math.toRadians(-bodyYaw)).transform(offset);

        return offset;
    }
}
