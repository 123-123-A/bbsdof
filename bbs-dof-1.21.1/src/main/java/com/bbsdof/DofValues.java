package com.bbsdof;

/**
 * Ids and limits of the lens properties this addon adds to BBS camera clips.
 *
 * <p>Every id is namespaced, so BBS keeps them verbatim when a scene is loaded
 * without this addon installed and writes them straight back on save. They are
 * ordinary BBS {@code Value} instances inside the clip's own value group, which
 * is what the keyframe tracks below address — nothing here holds a copy of the
 * data.</p>
 */
public class DofValues
{
    public static final String ENABLED = "bbsdof:enabled";
    public static final String FOCUS_MODE = "bbsdof:focus_mode";
    public static final String FOCUS_DISTANCE = "bbsdof:focus_distance";
    public static final String FOCUS_SPEED = "bbsdof:focus_speed";
    public static final String BLUR = "bbsdof:blur";
    public static final String SAMPLES = "bbsdof:samples";
    public static final String POINT_U = "bbsdof:point_u";
    public static final String POINT_V = "bbsdof:point_v";

    /* The world-space anchor behind the point mode. Tracking pins the focus to
     * this spot, so it stays on the same block while the camera moves instead of
     * measuring whatever depth happens to sit under a screen position. */
    public static final String POINT_TRACK = "bbsdof:point_track";
    public static final String POINT_SET = "bbsdof:point_set";
    public static final String POINT_X = "bbsdof:point_x";
    public static final String POINT_Y = "bbsdof:point_y";
    public static final String POINT_Z = "bbsdof:point_z";

    /* The replay the focus follows instead of the clicked block. The id is the
     * replay's stable id inside the film, so the value survives renaming and
     * reordering the replay list; an empty id means "no entity". */
    public static final String ENTITY_ID = "bbsdof:entity_id";

    /* Tilt-shift. When on it takes the defocus over from the lens model: the
     * blur is decided by a screen-space band whose two edges are the quad the
     * user drags on the preview, not by the distance to the focus plane. */
    public static final String TILT = "bbsdof:tilt";
    public static final String TILT_MODE = "bbsdof:tilt_mode";
    public static final String TILT_OFFSET = "bbsdof:tilt_offset";
    public static final String TILT_SHIFT = "bbsdof:tilt_shift";
    public static final String TILT_FOCUS = "bbsdof:tilt_focus";
    public static final String TILT_SHOW = "bbsdof:tilt_show";
    public static final String TILT_SHIFT_X = "bbsdof:tilt_shift_x";
    public static final String TILT_SHIFT_Y = "bbsdof:tilt_shift_y";

    /* Tilt: rotation of the band around the centre of the frame, in degrees.
     * This is the lens' tilt axis, which tips the sharp plane instead of
     * sliding it. */
    public static final String TILT_ANGLE = "bbsdof:tilt_angle";

    /* The four corners of the band, in preview space (0..1, origin top left),
     * in the order top left, top right, bottom right, bottom left. They are
     * kept as separate values so the preview can drag each one on its own. */
    public static final String TILT_X0 = "bbsdof:tilt_x0";
    public static final String TILT_Y0 = "bbsdof:tilt_y0";
    public static final String TILT_X1 = "bbsdof:tilt_x1";
    public static final String TILT_Y1 = "bbsdof:tilt_y1";
    public static final String TILT_X2 = "bbsdof:tilt_x2";
    public static final String TILT_Y2 = "bbsdof:tilt_y2";
    public static final String TILT_X3 = "bbsdof:tilt_x3";
    public static final String TILT_Y3 = "bbsdof:tilt_y3";

    /** Group holding the keyframe channels, added as a child of the clip. */
    public static final String TRACKS = "bbsdof:tracks";

    /* Channel ids inside {@link #TRACKS}. They become the row titles in BBS'
     * keyframe editor, so they are kept plain. */
    public static final String TRACK_BLUR = "blur";
    public static final String TRACK_SAMPLES = "samples";
    public static final String TRACK_FOCUS_DISTANCE = "focus_distance";
    public static final String TRACK_FOCUS_SPEED = "focus_speed";

    /* Focus modes, in the order the panel lists them. Only the manual mode uses
     * the focus distance; the automatic ones measure the scene depth in the
     * shader, exactly like a camera body deciding where to focus. The point mode
     * is the half-automatic one: it measures around a spot the user clicked in
     * the preview. */
    public static final int MODE_MANUAL = 0;
    public static final int MODE_CENTER = 1;
    public static final int MODE_REGION = 2;
    public static final int MODE_NEAREST = 3;
    public static final int MODE_FARTHEST = 4;
    public static final int MODE_AVERAGE = 5;
    public static final int MODE_POINT = 6;
    public static final int MODE_LAST = MODE_POINT;

    public static final int DEFAULT_FOCUS_MODE = MODE_MANUAL;
    public static final float DEFAULT_FOCUS_DISTANCE = 10F;
    public static final float DEFAULT_FOCUS_SPEED = 8F;
    public static final float DEFAULT_BLUR = 1F;
    public static final int DEFAULT_SAMPLES = 12;
    public static final float DEFAULT_POINT_U = 0.5F;
    public static final float DEFAULT_POINT_V = 0.5F;
    public static final boolean DEFAULT_POINT_TRACK = false;
    public static final String DEFAULT_ENTITY_ID = "";

    /* World coordinates of the tracked anchor. The same bound Minecraft itself
     * uses for block positions keeps the value inside a float's useful range. */
    public static final float WORLD_MIN = -30000000F;
    public static final float WORLD_MAX = 30000000F;

    public static final float FOCUS_DISTANCE_MIN = 0.05F;
    public static final float FOCUS_DISTANCE_MAX = 4096F;

    /* How quickly the focus eases towards its target, in "e-folds per second".
     * Zero snaps instantly, which is what a hard cut between two clips looks
     * like; small values turn every change into a slow focus pull. */
    public static final float FOCUS_SPEED_MIN = 0F;
    public static final float FOCUS_SPEED_MAX = 60F;

    public static final float BLUR_MIN = 0F;
    public static final float BLUR_MAX = 1000F;

    /* Taps the defocus gather takes per pixel. More taps spend GPU time on a
     * finer disc; fewer leave the disc visibly grainy and pixelated, which is
     * also the cheaper setting to render. */
    public static final int SAMPLES_MIN = 4;
    public static final int SAMPLES_MAX = 32;

    /* Preview-space coordinates of the point to focus on, 0..1 with the origin
     * in the top left corner of the frame. */
    public static final float POINT_MIN = 0F;
    public static final float POINT_MAX = 1F;

    /* What the band edge means. BAND keeps the strip between the two dragged
     * edges sharp, AXIS keeps the line halfway between them sharp, INVERSE
     * flips it so the strip is the blurred part. */
    public static final int TILT_MODE_BAND = 0;
    public static final int TILT_MODE_AXIS = 1;
    public static final int TILT_MODE_INVERSE = 2;
    /* The no-frills mode: one axis aligned rectangle, sharp inside and blur
     * growing outwards from its edges. It ignores the tilt angle, the lens
     * shift and the amount, so dragging the rectangle is the only thing there
     * is to do. */
    public static final int TILT_MODE_RECT = 3;
    public static final int TILT_MODE_LAST = TILT_MODE_RECT;
    public static final int DEFAULT_TILT_MODE = TILT_MODE_BAND;

    /* How hard the band pushes the defocus, as a multiplier. 1 is the everyday
     * tilt-shift look; small values give a hint of blur, large ones a miniature
     * that is only sharp in the middle. */
    public static final float TILT_OFFSET_MIN = 0F;
    public static final float TILT_OFFSET_MAX = 10F;
    public static final float DEFAULT_TILT_OFFSET = 1F;

    /* Screen-space shift of the band, in fractions of the frame. */
    public static final float TILT_SHIFT_MIN = -1F;
    public static final float TILT_SHIFT_MAX = 1F;

    /* Tilt rotation, in degrees around the centre of the frame. */
    public static final float TILT_ANGLE_MIN = -90F;
    public static final float TILT_ANGLE_MAX = 90F;
    public static final float DEFAULT_TILT_ANGLE = 0F;

    /* Defaults put a horizontal band across the middle of the frame. */
    public static final float DEFAULT_TILT_X0 = 0F;
    public static final float DEFAULT_TILT_Y0 = 0.38F;
    public static final float DEFAULT_TILT_X1 = 1F;
    public static final float DEFAULT_TILT_Y1 = 0.38F;
    public static final float DEFAULT_TILT_X2 = 1F;
    public static final float DEFAULT_TILT_Y2 = 0.62F;
    public static final float DEFAULT_TILT_X3 = 0F;
    public static final float DEFAULT_TILT_Y3 = 0.62F;
}
