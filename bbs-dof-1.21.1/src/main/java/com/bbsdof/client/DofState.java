package com.bbsdof.client;

import com.bbsdof.DofValues;
import mchorse.bbs_mod.utils.clips.Clip;

/**
 * The lens settings the frame being rendered uses.
 *
 * <p>The values are resolved once, when the clip is applied, so keyframe
 * tracks are evaluated at the right tick and the renderer only ever deals with
 * plain floats. A clip without keys resolves to its panel values, so the
 * behaviour is unchanged for scenes that never touch the tracks.</p>
 */
public class DofState
{
    /** The clip whose lens settings the current frame renders with, or null. */
    public static Clip clip;

    /** The clip's envelope factor, so overlapping clips fade instead of popping. */
    public static float strength;

    public static int mode;
    public static float focusDistance;
    public static float focusSpeed;
    public static float blur;
    public static int samples;
    public static float pointU;
    public static float pointV;

    /* Point mode anchor, in world space. Tracking makes the renderer measure the
     * camera's distance to this spot instead of reading depth under a screen
     * position, which is what keeps the focus attached to the same block while
     * the camera moves. */
    public static boolean track;
    public static boolean pointSet;
    public static float pointX;
    public static float pointY;
    public static float pointZ;

    /** The film replay the focus follows, or an empty string. */
    public static String entityId = "";

    /* World-space position of that replay's actor, captured every frame by the
     * film's entity renderer. The id it was seen with is kept so a stale
     * position is never mistaken for the newly picked actor. */
    public static String entitySeen = "";
    public static double entityX;
    public static double entityY;
    public static double entityZ;

    /* Last place the actor was drawn, kept across frames. When it leaves the
     * frame the reticle waits at the preview edge instead of disappearing, and
     * the panel can say the target is gone. */
    public static String entityLastId = "";
    public static double entityLastX;
    public static double entityLastY;
    public static double entityLastZ;
    public static float reticleU = 0.5F;
    public static float reticleV = 0.5F;
    /** True while the followed actor is out of frame or not drawn. */
    public static boolean entityLost;

    /* Tilt-shift. When `tilt` is on the band replaces the lens model entirely:
     * the radius comes from the screen-space distance to the band, not from
     * depth. The corners are the quad the preview lets the user drag. */
    public static boolean tilt;
    public static int tiltMode;
    public static float tiltOffset;
    public static boolean tiltShift;
    public static boolean tiltFocus;
    public static boolean tiltShow;
    public static float tiltShiftX;
    public static float tiltShiftY;
    public static float tiltAngle;
    public static float tiltX0;
    public static float tiltY0;
    public static float tiltX1;
    public static float tiltY1;
    public static float tiltX2;
    public static float tiltY2;
    public static float tiltX3;
    public static float tiltY3;

    /** Bumped whenever the bound clip changes, so the focus pass can snap instead of easing. */
    public static int generation;

    public static void reset()
    {
        clip = null;
        strength = 0F;
        mode = 0;
        focusDistance = 0F;
        focusSpeed = 0F;
        blur = 0F;
        samples = DofValues.DEFAULT_SAMPLES;
        pointU = 0.5F;
        pointV = 0.5F;
        track = false;
        pointSet = false;
        pointX = 0F;
        pointY = 0F;
        pointZ = 0F;
        entityId = "";
        entitySeen = "";
        entityLost = false;
        tilt = false;
        tiltMode = DofValues.DEFAULT_TILT_MODE;
        tiltOffset = DofValues.DEFAULT_TILT_OFFSET;
        tiltShift = false;
        tiltFocus = true;
        tiltShow = true;
        tiltShiftX = 0F;
        tiltShiftY = 0F;
        tiltAngle = DofValues.DEFAULT_TILT_ANGLE;
        tiltX0 = DofValues.DEFAULT_TILT_X0;
        tiltY0 = DofValues.DEFAULT_TILT_Y0;
        tiltX1 = DofValues.DEFAULT_TILT_X1;
        tiltY1 = DofValues.DEFAULT_TILT_Y1;
        tiltX2 = DofValues.DEFAULT_TILT_X2;
        tiltY2 = DofValues.DEFAULT_TILT_Y2;
        tiltX3 = DofValues.DEFAULT_TILT_X3;
        tiltY3 = DofValues.DEFAULT_TILT_Y3;
    }

    /**
     * Record where the tracked replay's actor is being drawn this frame. The
     * position is interpolated exactly like the film renders it, so the focus
     * follows the motion between keyframes too.
     */
    public static void captureEntity(String id, double x, double y, double z)
    {
        if (id == null || id.isEmpty() || !id.equals(entityId))
        {
            return;
        }

        entitySeen = id;
        entityX = x;
        entityY = y;
        entityZ = z;
        entityLastId = id;
        entityLastX = x;
        entityLastY = y;
        entityLastZ = z;
    }

    /**
     * Offer the clip BBS is applying right now. The clip with the strongest
     * envelope factor wins; a different clip always replaces the previous one
     * so a switch mid-transition is picked up immediately.
     */
    public static void bind(Clip candidate, float factor, int mode, float focusDistance, float focusSpeed, float blur, int samples, float pointU, float pointV, boolean track, boolean pointSet, float pointX, float pointY, float pointZ, String entityId, boolean tilt, int tiltMode, float tiltOffset, boolean tiltShift, boolean tiltFocus, boolean tiltShow, float tiltShiftX, float tiltShiftY, float tiltAngle, float[] corners)
    {
        factor = Math.max(0F, Math.min(factor, 1F));

        if (candidate == null || factor <= 0F)
        {
            return;
        }

        if (candidate != clip || factor >= strength)
        {
            if (candidate != clip)
            {
                generation += 1;
            }

            clip = candidate;
            strength = factor;
            DofState.mode = mode;
            DofState.focusDistance = focusDistance;
            DofState.focusSpeed = focusSpeed;
            DofState.blur = blur;
            DofState.samples = samples;
            DofState.pointU = pointU;
            DofState.pointV = pointV;
            DofState.track = track;
            DofState.pointSet = pointSet;
            DofState.pointX = pointX;
            DofState.pointY = pointY;
            DofState.pointZ = pointZ;
            DofState.entityId = entityId == null ? "" : entityId;

            DofState.tilt = tilt;
            DofState.tiltMode = tiltMode;
            DofState.tiltOffset = tiltOffset;
            DofState.tiltShift = tiltShift;
            DofState.tiltFocus = tiltFocus;
            DofState.tiltShow = tiltShow;
            DofState.tiltShiftX = tiltShiftX;
            DofState.tiltShiftY = tiltShiftY;
            DofState.tiltAngle = tiltAngle;

            if (corners != null && corners.length >= 8)
            {
                DofState.tiltX0 = corners[0];
                DofState.tiltY0 = corners[1];
                DofState.tiltX1 = corners[2];
                DofState.tiltY1 = corners[3];
                DofState.tiltX2 = corners[4];
                DofState.tiltY2 = corners[5];
                DofState.tiltX3 = corners[6];
                DofState.tiltY3 = corners[7];
            }
        }
    }
}
