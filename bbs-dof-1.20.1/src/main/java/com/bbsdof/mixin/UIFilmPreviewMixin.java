package com.bbsdof.mixin;

import com.bbsdof.DofValues;
import com.bbsdof.IDofClip;
import com.bbsdof.client.DofState;
import mchorse.bbs_mod.camera.Camera;
import mchorse.bbs_mod.camera.CameraUtils;
import mchorse.bbs_mod.settings.values.numeric.ValueFloat;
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

    /** How close the pointer must be to a tilt corner to grab it, in pixels. */
    private static final float TILT_GRAB = 12F;

    /** Drag state for a press inside the quad: the whole band moves. */
    private static final int TILT_DRAG_PAN = -2;

    /** Index of the tilt band corner being dragged, or -1. */
    private int bbsdof$tiltDrag = -1;

    /* Where the current pan started and the four corner values it started
     * from, so the band follows the pointer instead of accumulating rounding. */
    private final float[] bbsdof$panCorners = new float[8];
    private float bbsdof$panU;
    private float bbsdof$panV;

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

        /* The tilt band's corners sit on top of everything: grabbing one starts
         * a drag instead of re-aiming the focus point. */
        if (this.bbsdof$pickTiltCorner(clip, viewport, context))
        {
            cir.setReturnValue(true);

            return;
        }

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

    @Inject(method = "subMouseReleased", at = @At("RETURN"), cancellable = true)
    private void bbsdof$releaseTiltCorner(UIContext context, CallbackInfoReturnable<Boolean> cir)
    {
        if (this.bbsdof$tiltDrag != -1)
        {
            this.bbsdof$tiltDrag = -1;
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void bbsdof$renderOverlay(UIContext context, CallbackInfo ci)
    {
        Clip clip = this.panel.cameraEditor.getClip();
        Area viewport = ((UIFilmPreview) (Object) this).getViewport();

        if (viewport.w <= 0 || viewport.h <= 0 || this.bbsdof$modelEditing())
        {
            this.bbsdof$tiltDrag = -1;

            return;
        }

        this.bbsdof$renderTilt(context, clip, viewport);
        this.bbsdof$renderFocusPoint(context, clip, viewport);
    }

    private void bbsdof$renderFocusPoint(UIContext context, Clip clip, Area viewport)
    {
        IDofClip dof = this.bbsdof$pointModeClip(clip);

        if (dof == null)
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

    /**
     * Draws the tilt band and, while it is held, writes the pointer position
     * back into its values.
     *
     * <p>The band is what the shader measures its blur from, so dragging
     * reshapes the sharp strip live. Four corners can be pulled independently
     * into any quadrilateral, and pressing anywhere inside the quad slides the
     * whole thing.</p>
     */
    private void bbsdof$renderTilt(UIContext context, Clip clip, Area viewport)
    {
        IDofClip dof = this.bbsdof$tiltClip(clip);

        if (dof == null)
        {
            this.bbsdof$tiltDrag = -1;

            return;
        }

        if (this.bbsdof$tiltDrag >= 0)
        {
            this.bbsdof$dragTiltCorner(dof, viewport, context, this.bbsdof$tiltDrag);
        }
        else if (this.bbsdof$tiltDrag == TILT_DRAG_PAN)
        {
            this.bbsdof$dragTiltPan(dof, viewport, context);
        }

        float[] corners = this.bbsdof$tiltScreenCorners(dof, viewport);
        int accent = Colors.opaque(Colors.ACTIVE);
        int line = Colors.setA(Colors.ACTIVE, 0.8F);

        for (int i = 0; i < 4; i++)
        {
            int next = (i + 1) & 3;

            this.bbsdof$drawLine(
                context,
                corners[i * 2], corners[i * 2 + 1],
                corners[next * 2], corners[next * 2 + 1],
                line
            );
        }

        for (int i = 0; i < 4; i++)
        {
            float cx = corners[i * 2];
            float cy = corners[i * 2 + 1];
            float r = i == this.bbsdof$tiltDrag ? 7F : 5F;

            context.batcher.box(cx - r - 1F, cy - r - 1F, cx + r + 1F, cy + r + 1F, Colors.A50);
            context.batcher.box(cx - r, cy - r, cx + r, cy + r, accent);
        }
    }

    /**
     * Starts a tilt drag when the click lands on a corner or anywhere inside
     * the quad. Consuming the click keeps it from also re-aiming the focus
     * point or orbiting the camera.
     */
    private boolean bbsdof$pickTiltCorner(Clip clip, Area viewport, UIContext context)
    {
        if (context.mouseButton != 0)
        {
            return false;
        }

        IDofClip dof = this.bbsdof$tiltClip(clip);

        if (dof == null)
        {
            return false;
        }

        float[] corners = this.bbsdof$tiltScreenCorners(dof, viewport);
        int best = -1;
        float bestDistance = TILT_GRAB;

        for (int i = 0; i < 4; i++)
        {
            float dx = context.mouseX - corners[i * 2];
            float dy = context.mouseY - corners[i * 2 + 1];
            float distance = (float) Math.sqrt(dx * dx + dy * dy);

            if (distance <= bestDistance)
            {
                bestDistance = distance;
                best = i;
            }
        }

        if (best < 0 && !this.bbsdof$insideTilt(corners, context.mouseX, context.mouseY))
        {
            return false;
        }

        /* The rectangle mode keeps its four corners in a fixed order, so the
         * dragged handle always maps to the same pair of values. */
        if (dof.dofTiltMode().get() == DofValues.TILT_MODE_RECT)
        {
            this.bbsdof$normalizeRect(dof);
            corners = this.bbsdof$tiltScreenCorners(dof, viewport);
        }

        this.bbsdof$panU = (context.mouseX - viewport.x) / (float) viewport.w;
        this.bbsdof$panV = (context.mouseY - viewport.y) / (float) viewport.h;

        for (int i = 0; i < 4; i++)
        {
            ValueFloat x = this.bbsdof$tiltCornerX(dof, i);
            ValueFloat y = this.bbsdof$tiltCornerY(dof, i);

            this.bbsdof$panCorners[i * 2] = x == null ? 0F : x.get();
            this.bbsdof$panCorners[i * 2 + 1] = y == null ? 0F : y.get();
        }

        this.bbsdof$tiltDrag = best >= 0 ? best : TILT_DRAG_PAN;

        return true;
    }

    /** Writes the dragged corner back into its value, or the whole rectangle. */
    private void bbsdof$dragTiltCorner(IDofClip dof, Area viewport, UIContext context, int index)
    {
        float u = (context.mouseX - viewport.x) / (float) viewport.w;
        float v = (context.mouseY - viewport.y) / (float) viewport.h;

        if (dof.dofTiltMode().get() == DofValues.TILT_MODE_RECT)
        {
            this.bbsdof$dragRectCorner(dof, index, u, v);
            return;
        }

        /* The quad is stored unturned, so the pointer is mapped back into that
         * frame before it becomes a corner value. */
        float angle = (float) Math.toRadians(dof.dofTiltAngle().get());
        float ca = (float) Math.cos(angle);
        float sa = (float) Math.sin(angle);
        float shiftU = dof.dofTiltShift().get() ? dof.dofTiltShiftX().get() : 0F;
        float shiftV = dof.dofTiltShift().get() ? dof.dofTiltShiftY().get() : 0F;
        float cu = u - shiftU - 0.5F;
        float cv = v - shiftV - 0.5F;

        u = ca * cu + sa * cv + 0.5F;
        v = -sa * cu + ca * cv + 0.5F;

        this.bbsdof$setCorner(dof, index, u, v);
    }

    /**
     * Moves one handle of the axis aligned rectangle. The opposite pair of
     * corners is written along with it, which keeps the four values in the
     * top left, top right, bottom right, bottom left order the preview draws.
     */
    private void bbsdof$dragRectCorner(IDofClip dof, int index, float u, float v)
    {
        final float eps = 0.003F;
        float x0 = this.bbsdof$cornerValue(dof, 0, true);
        float x1 = this.bbsdof$cornerValue(dof, 1, true);
        float x2 = this.bbsdof$cornerValue(dof, 2, true);
        float x3 = this.bbsdof$cornerValue(dof, 3, true);
        float y0 = this.bbsdof$cornerValue(dof, 0, false);
        float y1 = this.bbsdof$cornerValue(dof, 1, false);
        float y2 = this.bbsdof$cornerValue(dof, 2, false);
        float y3 = this.bbsdof$cornerValue(dof, 3, false);

        switch (index)
        {
            case 0:
                this.bbsdof$setCornerX(dof, 0, this.bbsdof$clamp(u, 0F, x1 - eps));
                this.bbsdof$setCornerX(dof, 3, this.bbsdof$clamp(u, 0F, x1 - eps));
                this.bbsdof$setCornerY(dof, 0, this.bbsdof$clamp(v, 0F, y2 - eps));
                this.bbsdof$setCornerY(dof, 1, this.bbsdof$clamp(v, 0F, y2 - eps));
                break;
            case 1:
                this.bbsdof$setCornerX(dof, 1, this.bbsdof$clamp(u, x0 + eps, 1F));
                this.bbsdof$setCornerX(dof, 2, this.bbsdof$clamp(u, x0 + eps, 1F));
                this.bbsdof$setCornerY(dof, 1, this.bbsdof$clamp(v, 0F, y3 - eps));
                this.bbsdof$setCornerY(dof, 0, this.bbsdof$clamp(v, 0F, y3 - eps));
                break;
            case 2:
                this.bbsdof$setCornerX(dof, 2, this.bbsdof$clamp(u, x3 + eps, 1F));
                this.bbsdof$setCornerX(dof, 3, this.bbsdof$clamp(u, x3 + eps, 1F));
                this.bbsdof$setCornerY(dof, 2, this.bbsdof$clamp(v, y0 + eps, 1F));
                this.bbsdof$setCornerY(dof, 3, this.bbsdof$clamp(v, y0 + eps, 1F));
                break;
            default:
                this.bbsdof$setCornerX(dof, 3, this.bbsdof$clamp(u, 0F, x2 - eps));
                this.bbsdof$setCornerX(dof, 0, this.bbsdof$clamp(u, 0F, x2 - eps));
                this.bbsdof$setCornerY(dof, 3, this.bbsdof$clamp(v, y1 + eps, 1F));
                this.bbsdof$setCornerY(dof, 2, this.bbsdof$clamp(v, y1 + eps, 1F));
                break;
        }
    }

    /** Slides the whole quad with the pointer. */
    private void bbsdof$dragTiltPan(IDofClip dof, Area viewport, UIContext context)
    {
        float u = (context.mouseX - viewport.x) / (float) viewport.w;
        float v = (context.mouseY - viewport.y) / (float) viewport.h;
        float du = u - this.bbsdof$panU;
        float dv = v - this.bbsdof$panV;

        if (dof.dofTiltMode().get() == DofValues.TILT_MODE_RECT)
        {
            /* Move the box as one piece: the offset is clamped against the whole
             * box, so it stops at the frame edge instead of shrinking. */
            float minX = this.bbsdof$panCorners[0];
            float maxX = this.bbsdof$panCorners[0];
            float minY = this.bbsdof$panCorners[1];
            float maxY = this.bbsdof$panCorners[1];

            for (int i = 1; i < 4; i++)
            {
                minX = Math.min(minX, this.bbsdof$panCorners[i * 2]);
                maxX = Math.max(maxX, this.bbsdof$panCorners[i * 2]);
                minY = Math.min(minY, this.bbsdof$panCorners[i * 2 + 1]);
                maxY = Math.max(maxY, this.bbsdof$panCorners[i * 2 + 1]);
            }

            du = this.bbsdof$clamp(du, -minX, 1F - maxX);
            dv = this.bbsdof$clamp(dv, -minY, 1F - maxY);

            for (int i = 0; i < 4; i++)
            {
                this.bbsdof$setCorner(
                    dof,
                    i,
                    this.bbsdof$panCorners[i * 2] + du,
                    this.bbsdof$panCorners[i * 2 + 1] + dv
                );
            }

            return;
        }

        /* A screen space move is the quad-space move turned by the same angle,
         * because the shift cancels out between the two pointer positions. */
        float angle = (float) Math.toRadians(dof.dofTiltAngle().get());
        float ca = (float) Math.cos(angle);
        float sa = (float) Math.sin(angle);
        float cu = ca * du + sa * dv;
        float cv = -sa * du + ca * dv;

        for (int i = 0; i < 4; i++)
        {
            this.bbsdof$setCorner(
                dof,
                i,
                this.bbsdof$panCorners[i * 2] + cu,
                this.bbsdof$panCorners[i * 2 + 1] + cv
            );
        }
    }

    /** Puts the four rectangle values into top left, top right, bottom right, bottom left order. */
    private void bbsdof$normalizeRect(IDofClip dof)
    {
        float minX = 1F;
        float minY = 1F;
        float maxX = 0F;
        float maxY = 0F;

        for (int i = 0; i < 4; i++)
        {
            minX = Math.min(minX, this.bbsdof$cornerValue(dof, i, true));
            maxX = Math.max(maxX, this.bbsdof$cornerValue(dof, i, true));
            minY = Math.min(minY, this.bbsdof$cornerValue(dof, i, false));
            maxY = Math.max(maxY, this.bbsdof$cornerValue(dof, i, false));
        }

        float[] xs = {minX, maxX, maxX, minX};
        float[] ys = {minY, minY, maxY, maxY};

        for (int i = 0; i < 4; i++)
        {
            this.bbsdof$setCornerX(dof, i, xs[i]);
            this.bbsdof$setCornerY(dof, i, ys[i]);
        }
    }

    private float bbsdof$cornerValue(IDofClip dof, int index, boolean x)
    {
        ValueFloat value = x ? this.bbsdof$tiltCornerX(dof, index) : this.bbsdof$tiltCornerY(dof, index);

        return value == null ? 0F : value.get();
    }

    private void bbsdof$setCorner(IDofClip dof, int index, float u, float v)
    {
        this.bbsdof$setCornerX(dof, index, this.bbsdof$clamp(u, 0F, 1F));
        this.bbsdof$setCornerY(dof, index, this.bbsdof$clamp(v, 0F, 1F));
    }

    private void bbsdof$setCornerX(IDofClip dof, int index, float value)
    {
        ValueFloat x = this.bbsdof$tiltCornerX(dof, index);

        if (x != null && Math.abs(x.get() - value) > 0.0005F)
        {
            final float target = value;

            this.panel.cameraEditor.editMultiple(x, (v) -> v.set(target));
        }
    }

    private void bbsdof$setCornerY(IDofClip dof, int index, float value)
    {
        ValueFloat y = this.bbsdof$tiltCornerY(dof, index);

        if (y != null && Math.abs(y.get() - value) > 0.0005F)
        {
            final float target = value;

            this.panel.cameraEditor.editMultiple(y, (v) -> v.set(target));
        }
    }

    private float bbsdof$clamp(float value, float min, float max)
    {
        return Math.max(min, Math.min(value, max));
    }

    /** Even-odd test against the drawn quad. */
    private boolean bbsdof$insideTilt(float[] corners, float x, float y)
    {
        boolean inside = false;

        for (int i = 0, j = 3; i < 4; j = i++)
        {
            float xi = corners[i * 2];
            float yi = corners[i * 2 + 1];
            float xj = corners[j * 2];
            float yj = corners[j * 2 + 1];

            if (((yi > y) != (yj > y)) && (x < (xj - xi) * (y - yi) / (yj - yi) + xi))
            {
                inside = !inside;
            }
        }

        return inside;
    }

    /** The clip whose tilt band is shown on the preview, or null. */
    private IDofClip bbsdof$tiltClip(Clip clip)
    {
        if (!(clip instanceof IDofClip dof) || dof.dofEnabled() == null)
        {
            return null;
        }

        if (!dof.dofEnabled().get() || !dof.dofTilt().get() || !dof.dofTiltShow().get())
        {
            return null;
        }

        /* The lens wins in point focus mode, so the band is not doing anything
         * there and drawing it would only mislead. The rectangle mode is the
         * simple one and always takes over. */
        if (dof.dofTiltMode().get() != DofValues.TILT_MODE_RECT && dof.dofFocusMode().get() == DofValues.MODE_POINT)
        {
            return null;
        }

        return dof;
    }

    /** The four corners in screen pixels, in the order top left, top right, bottom right, bottom left. */
    private float[] bbsdof$tiltScreenCorners(IDofClip dof, Area viewport)
    {
        float[] corners = new float[8];

        /* The rectangle mode ignores the angle and the shift: its four values
         * are simply the bounds of an axis aligned box. */
        if (dof.dofTiltMode().get() == DofValues.TILT_MODE_RECT)
        {
            float minX = 1F;
            float minY = 1F;
            float maxX = 0F;
            float maxY = 0F;

            for (int i = 0; i < 4; i++)
            {
                minX = Math.min(minX, this.bbsdof$cornerValue(dof, i, true));
                maxX = Math.max(maxX, this.bbsdof$cornerValue(dof, i, true));
                minY = Math.min(minY, this.bbsdof$cornerValue(dof, i, false));
                maxY = Math.max(maxY, this.bbsdof$cornerValue(dof, i, false));
            }

            minX = this.bbsdof$clamp(minX, 0F, 1F);
            maxX = this.bbsdof$clamp(maxX, 0F, 1F);
            minY = this.bbsdof$clamp(minY, 0F, 1F);
            maxY = this.bbsdof$clamp(maxY, 0F, 1F);

            float[] xs = {minX, maxX, maxX, minX};
            float[] ys = {minY, minY, maxY, maxY};

            for (int i = 0; i < 4; i++)
            {
                corners[i * 2] = viewport.x + xs[i] * viewport.w;
                corners[i * 2 + 1] = viewport.y + ys[i] * viewport.h;
            }

            return corners;
        }

        /* Tilt turns the quad around the centre of the frame and the shift
         * slides it, exactly like the shader reads it back. */
        float angle = (float) Math.toRadians(dof.dofTiltAngle().get());
        float ca = (float) Math.cos(angle);
        float sa = (float) Math.sin(angle);
        float shiftU = dof.dofTiltShift().get() ? dof.dofTiltShiftX().get() : 0F;
        float shiftV = dof.dofTiltShift().get() ? dof.dofTiltShiftY().get() : 0F;

        for (int i = 0; i < 4; i++)
        {
            ValueFloat x = this.bbsdof$tiltCornerX(dof, i);
            ValueFloat y = this.bbsdof$tiltCornerY(dof, i);
            float u = x == null ? 0F : Math.max(DofValues.POINT_MIN, Math.min(x.get(), DofValues.POINT_MAX));
            float v = y == null ? 0F : Math.max(DofValues.POINT_MIN, Math.min(y.get(), DofValues.POINT_MAX));
            float du = u - 0.5F;
            float dv = v - 0.5F;

            u = ca * du - sa * dv + 0.5F + shiftU;
            v = sa * du + ca * dv + 0.5F + shiftV;

            corners[i * 2] = viewport.x + u * viewport.w;
            corners[i * 2 + 1] = viewport.y + v * viewport.h;
        }

        return corners;
    }

    private ValueFloat bbsdof$tiltCornerX(IDofClip dof, int index)
    {
        switch (index)
        {
            case 0: return dof.dofTiltX0();
            case 1: return dof.dofTiltX1();
            case 2: return dof.dofTiltX2();
            default: return dof.dofTiltX3();
        }
    }

    private ValueFloat bbsdof$tiltCornerY(IDofClip dof, int index)
    {
        switch (index)
        {
            case 0: return dof.dofTiltY0();
            case 1: return dof.dofTiltY1();
            case 2: return dof.dofTiltY2();
            default: return dof.dofTiltY3();
        }
    }

    /**
     * A hairline drawn as short fills. BBS' batcher only fills axis-aligned
     * boxes, and the band's edges turn into diagonals as soon as a corner is
     * pulled sideways, so the line is stepped in small segments.
     */
    private void bbsdof$drawLine(UIContext context, float x1, float y1, float x2, float y2, int color)
    {
        float dx = x2 - x1;
        float dy = y2 - y1;
        int steps = (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy)) / 6F);

        if (steps <= 0)
        {
            context.batcher.box(x1 - 1F, y1 - 1F, x1 + 1F, y1 + 1F, color);

            return;
        }

        for (int i = 0; i < steps; i++)
        {
            float t0 = i / (float) steps;
            float t1 = (i + 1) / (float) steps;
            float ax = x1 + dx * t0;
            float ay = y1 + dy * t0;
            float bx = x1 + dx * t1;
            float by = y1 + dy * t1;

            context.batcher.box(
                Math.min(ax, bx) - 1F, Math.min(ay, by) - 1F,
                Math.max(ax, bx) + 1F, Math.max(ay, by) + 1F,
                color
            );
        }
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

        /* The band and the lens cannot both decide the focus. Point focus now
         * wins in the band modes (the renderer parks tilt there), so clicking
         * always works. In the rectangle mode the box is the whole point, so
         * it keeps the preview. */
        if (!dof.dofEnabled().get() || dof.dofFocusMode().get() != DofValues.MODE_POINT)
        {
            return null;
        }

        if (dof.dofTilt().get() && dof.dofTiltMode().get() == DofValues.TILT_MODE_RECT)
        {
            return null;
        }

        return dof;
    }
}
