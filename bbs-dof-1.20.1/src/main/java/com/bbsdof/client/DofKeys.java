package com.bbsdof.client;

import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.l10n.keys.IKey;

/**
 * Translation keys of this addon.
 *
 * <p>Resolved lazily through {@link L10n#lang(String)}, so touching this class
 * before BBS has built its localisation is harmless and the strings follow the
 * player's language whenever BBS reloads it.</p>
 */
public class DofKeys
{
    public static final IKey SECTION = L10n.lang("bbsdof.ui.dof");

    public static final IKey ENABLED = L10n.lang("bbsdof.ui.dof.enabled");
    public static final IKey ENABLED_TOOLTIP = L10n.lang("bbsdof.ui.dof.enabled.tooltip");

    /* Kept short on purpose: the clip panel column is 140 px wide, and a long
     * label would be clipped into an ellipsis. The full wording lives in the
     * tooltips. */
    public static final IKey FOCUS_MODE = L10n.lang("bbsdof.ui.dof.focus_mode");
    public static final IKey FOCUS_MODE_TOOLTIP = L10n.lang("bbsdof.ui.dof.focus_mode.tooltip");
    public static final IKey FOCUS_MODE_MANUAL = L10n.lang("bbsdof.ui.dof.focus_mode.manual");
    public static final IKey FOCUS_MODE_CENTER = L10n.lang("bbsdof.ui.dof.focus_mode.center");
    public static final IKey FOCUS_MODE_REGION = L10n.lang("bbsdof.ui.dof.focus_mode.region");
    public static final IKey FOCUS_MODE_NEAREST = L10n.lang("bbsdof.ui.dof.focus_mode.nearest");
    public static final IKey FOCUS_MODE_FARTHEST = L10n.lang("bbsdof.ui.dof.focus_mode.farthest");
    public static final IKey FOCUS_MODE_AVERAGE = L10n.lang("bbsdof.ui.dof.focus_mode.average");
    public static final IKey FOCUS_MODE_POINT = L10n.lang("bbsdof.ui.dof.focus_mode.point");

    public static final IKey POINT_TRACK = L10n.lang("bbsdof.ui.dof.point_track");
    public static final IKey POINT_TRACK_TOOLTIP = L10n.lang("bbsdof.ui.dof.point_track.tooltip");

    public static final IKey ENTITY_SECTION = L10n.lang("bbsdof.ui.dof.entity");
    public static final IKey ENTITY_SECTION_TOOLTIP = L10n.lang("bbsdof.ui.dof.entity.tooltip");
    public static final IKey ENTITY_NONE = L10n.lang("bbsdof.ui.dof.entity.none");
    public static final IKey ENTITY_LOST = L10n.lang("bbsdof.ui.dof.entity.lost");

    public static final IKey FOCUS_DISTANCE = L10n.lang("bbsdof.ui.dof.focus_distance");
    public static final IKey FOCUS_DISTANCE_TOOLTIP = L10n.lang("bbsdof.ui.dof.focus_distance.tooltip");

    public static final IKey FOCUS_SPEED = L10n.lang("bbsdof.ui.dof.focus_speed");
    public static final IKey FOCUS_SPEED_TOOLTIP = L10n.lang("bbsdof.ui.dof.focus_speed.tooltip");

    public static final IKey BLUR = L10n.lang("bbsdof.ui.dof.blur");
    public static final IKey BLUR_TOOLTIP = L10n.lang("bbsdof.ui.dof.blur.tooltip");

    public static final IKey SAMPLES = L10n.lang("bbsdof.ui.dof.samples");
    public static final IKey SAMPLES_TOOLTIP = L10n.lang("bbsdof.ui.dof.samples.tooltip");

    public static final IKey TRACKS = L10n.lang("bbsdof.ui.dof.tracks");
    public static final IKey TRACKS_TOOLTIP = L10n.lang("bbsdof.ui.dof.tracks.tooltip");

    /* Row titles in BBS' keyframe editor, one per channel. */
    public static final IKey TRACK_BLUR = L10n.lang("bbsdof.ui.dof.track.blur");
    public static final IKey TRACK_SAMPLES = L10n.lang("bbsdof.ui.dof.track.samples");
    public static final IKey TRACK_FOCUS_DISTANCE = L10n.lang("bbsdof.ui.dof.track.focus_distance");
    public static final IKey TRACK_FOCUS_MODE = L10n.lang("bbsdof.ui.dof.track.focus_mode");
    public static final IKey TRACK_FOCUS_SPEED = L10n.lang("bbsdof.ui.dof.track.focus_speed");
}
