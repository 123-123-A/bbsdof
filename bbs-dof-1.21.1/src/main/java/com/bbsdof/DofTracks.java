package com.bbsdof;

import mchorse.bbs_mod.settings.values.core.ValueGroup;
import mchorse.bbs_mod.utils.keyframes.KeyframeChannel;
import mchorse.bbs_mod.utils.keyframes.factories.KeyframeFactories;

/**
 * The lens parameters as keyframe channels.
 *
 * <p>This group is added as a child of the clip's own value group, which is
 * where BBS looks for keyframeable tracks: a channel only gets a timeline row
 * when it is a direct child of the group being edited. BBS' own {@code
 * CurveClip} works the same way. Nothing is overridden here — the default
 * group serialisation creates the channels up front and then fills them from
 * the saved data, so an empty track costs nothing and a loaded one keeps its
 * keyframes.</p>
 *
 * <p>An empty channel means "use the static value from the panel", so a clip
 * with no keys behaves exactly as before the tracks existed.</p>
 */
public class DofTracks extends ValueGroup
{
    public final KeyframeChannel<Double> blur;
    public final KeyframeChannel<Double> samples;
    public final KeyframeChannel<Double> focusDistance;
    public final KeyframeChannel<Double> focusMode;
    public final KeyframeChannel<Double> focusSpeed;

    public DofTracks()
    {
        super(DofValues.TRACKS);

        this.add(this.blur = new KeyframeChannel<>(DofValues.TRACK_BLUR, KeyframeFactories.DOUBLE));
        this.add(this.samples = new KeyframeChannel<>(DofValues.TRACK_SAMPLES, KeyframeFactories.DOUBLE));
        this.add(this.focusDistance = new KeyframeChannel<>(DofValues.TRACK_FOCUS_DISTANCE, KeyframeFactories.DOUBLE));
        this.add(this.focusMode = new KeyframeChannel<>(DofValues.TRACK_FOCUS_MODE, KeyframeFactories.DOUBLE));
        this.add(this.focusSpeed = new KeyframeChannel<>(DofValues.TRACK_FOCUS_SPEED, KeyframeFactories.DOUBLE));
    }

    public float blur(float tick, float fallback)
    {
        return this.blur.isEmpty() ? fallback : this.blur.interpolate(tick).floatValue();
    }

    public int samples(float tick, int fallback)
    {
        if (this.samples.isEmpty())
        {
            return fallback;
        }

        int value = (int) Math.round(this.samples.interpolate(tick));

        return Math.max(DofValues.SAMPLES_MIN, Math.min(value, DofValues.SAMPLES_MAX));
    }

    public float focusDistance(float tick, float fallback)
    {
        return this.focusDistance.isEmpty() ? fallback : this.focusDistance.interpolate(tick).floatValue();
    }

    public float focusSpeed(float tick, float fallback)
    {
        return this.focusSpeed.isEmpty() ? fallback : this.focusSpeed.interpolate(tick).floatValue();
    }

    public int focusMode(float tick, int fallback)
    {
        if (this.focusMode.isEmpty())
        {
            return fallback;
        }

        int mode = (int) Math.round(this.focusMode.interpolate(tick));

        return Math.max(DofValues.MODE_MANUAL, Math.min(mode, DofValues.MODE_LAST));
    }
}
