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

    /** Group holding the keyframe channels, added as a child of the clip. */
    public static final String TRACKS = "bbsdof:tracks";

    /* Channel ids inside {@link #TRACKS}. They become the row titles in BBS'
     * keyframe editor, so they are kept plain. */
    public static final String TRACK_BLUR = "blur";
    public static final String TRACK_SAMPLES = "samples";
    public static final String TRACK_FOCUS_DISTANCE = "focus_distance";
    public static final String TRACK_FOCUS_MODE = "focus_mode";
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
}
