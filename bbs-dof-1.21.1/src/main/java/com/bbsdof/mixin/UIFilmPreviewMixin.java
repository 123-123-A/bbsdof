package com.bbsdof.mixin;

import com.bbsdof.DofValues;
import com.bbsdof.IDofClip;
import com.bbsdof.client.DofState;
import mchorse.bbs_mod.camera.Camera;
import mchorse.bbs_mod.camera.CameraUtils;
import mchorse.bbs_mod.ui.film.UIFilmPanel;
import mchorse.bbs_mod.ui.film.UIFilmPreview;
import mchorse.bbs_mod.ui.framework.UIContext;
import mchorse.bbs_mod.ui.utils.Area;
import mchorse.bbs_mod.utils.RayTracing;
import mchorse.bbs_mod.utils.clips.Clip;
import mchorse.bbs_mod.utils.colors.Colors;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.joml.Vector2f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Half-automatic focusing: while the lens is in point mode, clicking anywhere on
 * the preview stores that spot and the shader measures the depth there.
 *
 * <p>The click is taken from {@code subMouseClicked} only when nothing else
 * wanted it. BBS runs the preview's children before the preview itself and then
 * tries the target picker, the orbit gizmo, the placement gizmo and the replay
 * editor in turn; consuming a click they ignored would make framing the shot
 * impossible. A small reticle marks the spot so it is clear what will be
 * measured.</p>
 *
 * <p>While the replay editor is open the preview belongs to it: models are
 * selected and dragged there, so neither the reticle nor the click is taken.
 * With tracking on, a click also pins the spot in world space and the reticle
 * follows that anchor as the camera moves instead of sitting at a fixed screen
 * position.</p>
 */
@Mixin(UIFilmPreview.class)
public abstract class UIFilmPreviewMixin
{
    /** How far a tracking click looks for a block, in blocks. */
    private static final float TRACK_REACH = 256F;

    @Shadow
    private UIFilmPanel panel;

    @Inject(method = "subMouseClicked", at = @At("RETURN"), cancellable = true)
    private void bbsdof$pickFocusPoint(UIContext context, CallbackInfoReturnable<Boolean> cir)
    {
        if (cir.getReturnValue() || this.bbsdof$modelEditing())
        {
            return;
        }

        UIFilmPreview preview = (UIFilmPreview) (Object) this;
        Area viewport = preview.getViewport();

        if (viewport.w <= 0 || viewport.h <= 0 || !viewport.isInside(context))
        {
            return;
        }

        Clip clip = this.panel.cameraEditor.getClip();
        IDofClip dof = this.bbsdof$pointModeClip(clip);

        if (dof == null)
        {
            return;
        }

        float u = (context.mouseX - viewport.x) / (float) viewport.w;
        float v = (context.mouseY - viewport.y) / (float) viewport.h;

        final float pointU = Math.max(DofValues.POINT_MIN, Math.min(u, DofValues.POINT_MAX));
        final float pointV = Math.max(DofValues.POINT_MIN, Math.min(v, DofValues.POINT_MAX));

        this.panel.cameraEditor.editMultiple(dof.dofPointU(), (value) -> value.set(pointU));
        this.panel.cameraEditor.editMultiple(dof.dofPointV(), (value) -> value.set(pointV));

        if (dof.dofPointTrack().get())
        {
            this.bbsdof$trackPoint(dof, viewport, context);
        }

        cir.setReturnValue(true);
    }

    /**
     * Casts the click into the world and stores the block it lands on, so the
     * renderer can measure the camera's distance to that block every frame. A
     * click into the sky pins the far end of the same ray, which keeps the
     * reticle where the click was made.
     */
    private void bbsdof$trackPoint(IDofClip dof, Area viewport, UIContext context)
    {
        Camera camera = this.panel.getCamera();
        World world = MinecraftClient.getInstance().world;

        if (camera == null || world == null)
        {
            return;
        }

        Vector3f offset = new Vector3f();
        Vector3f direction = CameraUtils.getMouseRay(camera.projection, camera.view, context.mouseX, context.mouseY, viewport.x, viewport.y, viewport.w, viewport.h, offset);
        Vector3d origin = new Vector3d(camera.position).add(offset.x, offset.y, offset.z);
        BlockHitResult hit = RayTracing.rayTrace(world, RayTracing.fromVector3d(origin), RayTracing.fromVector3f(direction), TRACK_REACH);
        Vector3d point;

        if (hit.getType() == HitResult.Type.MISS)
        {
            point = new Vector3d(origin).add((double) direction.x * TRACK_REACH, (double) direction.y * TRACK_REACH, (double) direction.z * TRACK_REACH);
        }
        else
        {
            /* The block's centre rather than the face that was hit: the focus
             * box is drawn around this point, so it has to sit on the block
             * instead of hanging half a block off its surface. */
            BlockPos pos = hit.getBlockPos();

            point = new Vector3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
        }

        this.panel.cameraEditor.editMultiple(dof.dofPointX(), (value) -> value.set((float) point.x));
        this.panel.cameraEditor.editMultiple(dof.dofPointY(), (value) -> value.set((float) point.y));
        this.panel.cameraEditor.editMultiple(dof.dofPointZ(), (value) -> value.set((float) point.z));
        this.panel.cameraEditor.editMultiple(dof.dofPointSet(), (value) -> value.set(true));
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void bbsdof$renderFocusPoint(UIContext context, CallbackInfo ci)
    {
        Clip clip = this.panel.cameraEditor.getClip();
        IDofClip dof = this.bbsdof$pointModeClip(clip);

        if (dof == null || this.bbsdof$modelEditing())
        {
            return;
        }

        Area viewport = ((UIFilmPreview) (Object) this).getViewport();

        if (viewport.w <= 0 || viewport.h <= 0)
        {
            return;
        }

        /* A finder box in preview space: the actor's outline, the tracked block,
         * or a small square on a plain clicked spot. */
        float[] box;

        String entity = dof.dofEntityId().get();

        if (dof.dofPointTrack().get() && entity != null && !entity.isEmpty())
        {
            /* The actor is the anchor: the box frames the model itself, so it
             * walks and turns with the replay instead of marking a block. Once it
             * steps out of the frame the box parks against the edge and the
             * panel reports the target as lost, rather than the mark flickering
             * away and leaving no hint of where the actor went. */
            boolean seen = entity.equals(DofState.entitySeen);

            if (!seen && !entity.equals(DofState.entityLastId))
            {
                DofState.entityLost = true;

                return;
            }

            double x = seen ? DofState.entityX : DofState.entityLastX;
            double y = seen ? DofState.entityY : DofState.entityLastY;
            double z = seen ? DofState.entityZ : DofState.entityLastZ;

            /* A player-wide, two block tall box around the feet. Films here are
             * animated with player models, so one size frames every actor at
             * every distance without measuring the model itself. */
            box = this.bbsdof$projectBox(x - 0.5D, y, z - 0.5D, x + 0.5D, y + 2D, z + 0.5D);

            if (box == null)
            {
                /* Behind the lens: no direction to point at, so the box stays
                 * where it last sat inside the preview. */
                DofState.entityLost = true;
                box = this.bbsdof$pointBox(DofState.reticleU, DofState.reticleV);

                this.bbsdof$drawPointBox(context, viewport, box);
                return;
            }

            float cu = (box[0] + box[2]) * 0.5F;
            float cv = (box[1] + box[3]) * 0.5F;

            /* The centre decides whether the actor is gone: a close-up can hang
             * over the frame edge while the actor is still squarely in shot. */
            DofState.entityLost = !seen || cu < 0F || cu > 1F || cv < 0F || cv > 1F;

            box = this.bbsdof$fitBox(box);
            DofState.reticleU = (box[0] + box[2]) * 0.5F;
            DofState.reticleV = (box[1] + box[3]) * 0.5F;
        }
        else if (dof.dofPointTrack().get() && dof.dofPointSet().get())
        {
            float x = dof.dofPointX().get();
            float y = dof.dofPointY().get();
            float z = dof.dofPointZ().get();

            box = this.bbsdof$projectBox(x - 0.5F, y - 0.5F, z - 0.5F, x + 0.5F, y + 0.5F, z + 0.5F);

            if (box == null)
            {
                return;
            }

            box = this.bbsdof$fitBox(box);
        }
        else
        {
            float u = Math.max(DofValues.POINT_MIN, Math.min(dof.dofPointU().get(), DofValues.POINT_MAX));
            float v = Math.max(DofValues.POINT_MIN, Math.min(dof.dofPointV().get(), DofValues.POINT_MAX));

            this.bbsdof$drawPointBox(context, viewport, this.bbsdof$pointBox(u, v));
            return;
        }

        this.bbsdof$drawBox(
            context,
            viewport.x + box[0] * viewport.w,
            viewport.y + box[1] * viewport.h,
            viewport.x + box[2] * viewport.w,
            viewport.y + box[3] * viewport.h
        );
    }

    /** Draws the small finder box used when there is no 3D subject to outline. */
    private void bbsdof$drawPointBox(UIContext context, Area viewport, float[] box)
    {
        float cx = viewport.x + (box[0] + box[2]) * 0.5F * viewport.w;
        float cy = viewport.y + (box[1] + box[3]) * 0.5F * viewport.h;
        float r = 9F;

        this.bbsdof$drawBox(context, cx - r, cy - r, cx + r, cy + r);
    }

    /**
     * Camera-style tracking box: four corner brackets over a faint frame, drawn
     * in the accent colour BBS uses for selected UI so it reads as part of the
     * interface rather than as something baked into the shot.
     */
    private void bbsdof$drawBox(UIContext context, float x1, float y1, float x2, float y2)
    {
        /* Keep a degenerate projection (a point seen edge-on) clickable-looking
         * instead of collapsing the brackets into a dot. */
        float minSize = 14F;

        if (x2 - x1 < minSize)
        {
            float cx = (x1 + x2) * 0.5F;

            x1 = cx - minSize * 0.5F;
            x2 = cx + minSize * 0.5F;
        }

        if (y2 - y1 < minSize)
        {
            float cy = (y1 + y2) * 0.5F;

            y1 = cy - minSize * 0.5F;
            y2 = cy + minSize * 0.5F;
        }

        int accent = Colors.opaque(Colors.ACTIVE);
        float len = Math.max(6F, Math.min(Math.min(x2 - x1, y2 - y1) * 0.3F, 22F));
        float thickness = 2F;

        /* A dark hairline behind the accent, so the box stays readable against
         * a bright sky as well as a dark cave. */
        context.batcher.outline(x1 - 1F, y1 - 1F, x2 + 1F, y2 + 1F, Colors.A50);
        context.batcher.outline(x1, y1, x2, y2, Colors.setA(Colors.ACTIVE, 0.5F));

        context.batcher.box(x1, y1, x1 + len, y1 + thickness, accent);
        context.batcher.box(x1, y1, x1 + thickness, y1 + len, accent);

        context.batcher.box(x2 - len, y1, x2, y1 + thickness, accent);
        context.batcher.box(x2 - thickness, y1, x2, y1 + len, accent);

        context.batcher.box(x1, y2 - thickness, x1 + len, y2, accent);
        context.batcher.box(x1, y2 - len, x1 + thickness, y2, accent);

        context.batcher.box(x2 - len, y2 - thickness, x2, y2, accent);
        context.batcher.box(x2 - thickness, y2 - len, x2, y2, accent);
    }

    /**
     * Screen bounds of a world box, in 0..1 preview space, or null when every
     * corner sits behind the lens. Corners that are behind are skipped instead
     * of poisoning the result, so a close-up still frames what is in front.
     */
    private float[] bbsdof$projectBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ)
    {
        float minU = Float.MAX_VALUE;
        float minV = Float.MAX_VALUE;
        float maxU = -Float.MAX_VALUE;
        float maxV = -Float.MAX_VALUE;
        boolean any = false;

        for (int i = 0; i < 8; i++)
        {
            Vector2f projected = this.bbsdof$projectRaw(
                (i & 1) == 0 ? minX : maxX,
                (i & 2) == 0 ? minY : maxY,
                (i & 4) == 0 ? minZ : maxZ
            );

            if (projected == null)
            {
                continue;
            }

            any = true;
            minU = Math.min(minU, projected.x);
            minV = Math.min(minV, projected.y);
            maxU = Math.max(maxU, projected.x);
            maxV = Math.max(maxV, projected.y);
        }

        return any ? new float[] {minU, minV, maxU, maxV} : null;
    }

    /** Keeps a box inside the preview, holding its size when it fits. */
    private float[] bbsdof$fitBox(float[] box)
    {
        float margin = 0.02F;
        float width = Math.min(box[2] - box[0], 1F - margin * 2F);
        float height = Math.min(box[3] - box[1], 1F - margin * 2F);
        float cx = Math.max(margin + width * 0.5F, Math.min((box[0] + box[2]) * 0.5F, 1F - margin - width * 0.5F));
        float cy = Math.max(margin + height * 0.5F, Math.min((box[1] + box[3]) * 0.5F, 1F - margin - height * 0.5F));

        return new float[] {cx - width * 0.5F, cy - height * 0.5F, cx + width * 0.5F, cy + height * 0.5F};
    }

    /** A zero sized box at the given preview point, grown to the finder size when drawn. */
    private float[] bbsdof$pointBox(float u, float v)
    {
        return new float[] {u, v, u, v};
    }

    /** Same as {@link #bbsdof$project}, but keeps the result even outside the frame. */
    private Vector2f bbsdof$projectRaw(double x, double y, double z)
    {
        Camera camera = this.panel.getCamera();

        if (camera == null)
        {
            return null;
        }

        Vector4f clip = new Vector4f(
            (float) (x - camera.position.x),
            (float) (y - camera.position.y),
            (float) (z - camera.position.z),
            1F
        ).mul(camera.view).mul(camera.projection);

        if (clip.w <= 1.0e-3F)
        {
            return null;
        }

        float u = clip.x / clip.w * 0.5F + 0.5F;
        float v = 1F - (clip.y / clip.w * 0.5F + 0.5F);

        return new Vector2f(u, v);
    }

    /** True while the replay editor owns the preview and its mouse. */
    private boolean bbsdof$modelEditing()
    {
        return this.panel != null && this.panel.replayEditor != null && this.panel.replayEditor.isVisible();
    }

    private IDofClip bbsdof$pointModeClip(Clip clip)
    {
        if (!(clip instanceof IDofClip dof) || dof.dofEnabled() == null)
        {
            return null;
        }

        if (!dof.dofEnabled().get() || dof.dofFocusMode().get() != DofValues.MODE_POINT)
        {
            return null;
        }

        return dof;
    }
}
