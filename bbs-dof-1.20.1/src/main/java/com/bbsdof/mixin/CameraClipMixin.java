package com.bbsdof.mixin;

import com.bbsdof.DofTargets;
import com.bbsdof.DofTracks;
import com.bbsdof.DofValues;
import com.bbsdof.IDofClip;
import com.bbsdof.client.DofState;
import mchorse.bbs_mod.camera.clips.CameraClip;
import mchorse.bbs_mod.camera.data.Position;
import mchorse.bbs_mod.settings.values.core.ValueGroup;
import mchorse.bbs_mod.settings.values.core.ValueString;
import mchorse.bbs_mod.settings.values.numeric.ValueBoolean;
import mchorse.bbs_mod.settings.values.numeric.ValueFloat;
import mchorse.bbs_mod.settings.values.numeric.ValueInt;
import mchorse.bbs_mod.utils.clips.Clip;
import mchorse.bbs_mod.utils.clips.ClipContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds the lens properties to the camera clips that own the shot, and marks
 * which clip the current frame is rendered with.
 */
@Mixin(CameraClip.class)
public abstract class CameraClipMixin implements IDofClip
{
    @Inject(method = "<init>", at = @At("RETURN"))
    private void bbsdof$addValues(CallbackInfo ci)
    {
        if (!DofTargets.supports(this))
        {
            return;
        }

        ValueGroup group = (ValueGroup) (Object) this;

        group.add(new ValueBoolean(DofValues.ENABLED, false));
        group.add(new ValueInt(DofValues.FOCUS_MODE, DofValues.DEFAULT_FOCUS_MODE, DofValues.MODE_MANUAL, DofValues.MODE_LAST));
        group.add(new ValueFloat(DofValues.FOCUS_DISTANCE, DofValues.DEFAULT_FOCUS_DISTANCE, DofValues.FOCUS_DISTANCE_MIN, DofValues.FOCUS_DISTANCE_MAX));
        group.add(new ValueFloat(DofValues.FOCUS_SPEED, DofValues.DEFAULT_FOCUS_SPEED, DofValues.FOCUS_SPEED_MIN, DofValues.FOCUS_SPEED_MAX));
        group.add(new ValueFloat(DofValues.BLUR, DofValues.DEFAULT_BLUR, DofValues.BLUR_MIN, DofValues.BLUR_MAX));
        group.add(new ValueInt(DofValues.SAMPLES, DofValues.DEFAULT_SAMPLES, DofValues.SAMPLES_MIN, DofValues.SAMPLES_MAX));
        group.add(new ValueFloat(DofValues.POINT_U, DofValues.DEFAULT_POINT_U, DofValues.POINT_MIN, DofValues.POINT_MAX));
        group.add(new ValueFloat(DofValues.POINT_V, DofValues.DEFAULT_POINT_V, DofValues.POINT_MIN, DofValues.POINT_MAX));
        group.add(new ValueBoolean(DofValues.POINT_TRACK, DofValues.DEFAULT_POINT_TRACK));
        group.add(new ValueBoolean(DofValues.POINT_SET, false));
        group.add(new ValueFloat(DofValues.POINT_X, 0F, DofValues.WORLD_MIN, DofValues.WORLD_MAX));
        group.add(new ValueFloat(DofValues.POINT_Y, 0F, DofValues.WORLD_MIN, DofValues.WORLD_MAX));
        group.add(new ValueFloat(DofValues.POINT_Z, 0F, DofValues.WORLD_MIN, DofValues.WORLD_MAX));
        group.add(new ValueString(DofValues.ENTITY_ID, DofValues.DEFAULT_ENTITY_ID));

        /* The keyframe tracks live in their own group, as a direct child of the
         * clip — that is where the keyframe editor looks for them. */
        group.add(new DofTracks());
    }

    @Inject(method = "apply", at = @At("HEAD"))
    private void bbsdof$bind(ClipContext context, Position position, CallbackInfo ci)
    {
        ValueBoolean enabled = this.dofEnabled();

        if (enabled == null || !enabled.get())
        {
            return;
        }

        Clip clip = (Clip) (Object) this;

        if (!clip.enabled.get())
        {
            return;
        }

        float tick = context.relativeTick + context.transition;
        DofTracks tracks = this.dofTracks();
        float blur = this.dofBlur().get();
        int samples = this.dofSamples().get();
        float distance = this.dofFocusDistance().get();
        float speed = this.dofFocusSpeed().get();
        int mode = this.dofFocusMode().get();

        /* A keyed channel wins over the static value; an empty channel means
         * the panel value stands. */
        if (tracks != null)
        {
            blur = tracks.blur(tick, blur);
            samples = tracks.samples(tick, samples);
            distance = tracks.focusDistance(tick, distance);
            speed = tracks.focusSpeed(tick, speed);
            mode = tracks.focusMode(tick, mode);
        }

        DofState.bind(
            clip,
            clip.envelope.factorEnabled(clip.duration.get(), tick),
            mode,
            distance,
            speed,
            blur,
            samples,
            this.dofPointU().get(),
            this.dofPointV().get(),
            this.dofPointTrack().get(),
            this.dofPointSet().get(),
            this.dofPointX().get(),
            this.dofPointY().get(),
            this.dofPointZ().get(),
            this.dofEntityId().get()
        );
    }

    @Override
    public ValueBoolean dofEnabled()
    {
        return (ValueBoolean) ((ValueGroup) (Object) this).get(DofValues.ENABLED);
    }

    @Override
    public ValueInt dofFocusMode()
    {
        return (ValueInt) ((ValueGroup) (Object) this).get(DofValues.FOCUS_MODE);
    }

    @Override
    public ValueFloat dofFocusDistance()
    {
        return (ValueFloat) ((ValueGroup) (Object) this).get(DofValues.FOCUS_DISTANCE);
    }

    @Override
    public ValueFloat dofFocusSpeed()
    {
        return (ValueFloat) ((ValueGroup) (Object) this).get(DofValues.FOCUS_SPEED);
    }

    @Override
    public ValueFloat dofBlur()
    {
        return (ValueFloat) ((ValueGroup) (Object) this).get(DofValues.BLUR);
    }

    @Override
    public ValueInt dofSamples()
    {
        return (ValueInt) ((ValueGroup) (Object) this).get(DofValues.SAMPLES);
    }

    @Override
    public ValueFloat dofPointU()
    {
        return (ValueFloat) ((ValueGroup) (Object) this).get(DofValues.POINT_U);
    }

    @Override
    public ValueFloat dofPointV()
    {
        return (ValueFloat) ((ValueGroup) (Object) this).get(DofValues.POINT_V);
    }

    @Override
    public ValueBoolean dofPointTrack()
    {
        return (ValueBoolean) ((ValueGroup) (Object) this).get(DofValues.POINT_TRACK);
    }

    @Override
    public ValueBoolean dofPointSet()
    {
        return (ValueBoolean) ((ValueGroup) (Object) this).get(DofValues.POINT_SET);
    }

    @Override
    public ValueFloat dofPointX()
    {
        return (ValueFloat) ((ValueGroup) (Object) this).get(DofValues.POINT_X);
    }

    @Override
    public ValueFloat dofPointY()
    {
        return (ValueFloat) ((ValueGroup) (Object) this).get(DofValues.POINT_Y);
    }

    @Override
    public ValueFloat dofPointZ()
    {
        return (ValueFloat) ((ValueGroup) (Object) this).get(DofValues.POINT_Z);
    }

    @Override
    public ValueString dofEntityId()
    {
        return (ValueString) ((ValueGroup) (Object) this).get(DofValues.ENTITY_ID);
    }

    @Override
    public DofTracks dofTracks()
    {
        return (DofTracks) ((ValueGroup) (Object) this).get(DofValues.TRACKS);
    }
}
