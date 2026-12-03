package com.bbsdof;

import mchorse.bbs_mod.settings.values.core.ValueString;
import mchorse.bbs_mod.settings.values.numeric.ValueBoolean;
import mchorse.bbs_mod.settings.values.numeric.ValueFloat;
import mchorse.bbs_mod.settings.values.numeric.ValueInt;

/**
 * Implemented on BBS camera clips by {@code CameraClipMixin}. The values are
 * added in the clip's constructor so they take part in the same copy, undo and
 * save/load pipeline as BBS's own properties.
 */
public interface IDofClip
{
    ValueBoolean dofEnabled();

    ValueInt dofFocusMode();

    ValueFloat dofFocusDistance();

    ValueFloat dofFocusSpeed();

    ValueFloat dofBlur();

    ValueInt dofSamples();

    ValueFloat dofPointU();

    ValueFloat dofPointV();

    ValueBoolean dofPointTrack();

    /** Whether a world-space anchor has been picked yet. */
    ValueBoolean dofPointSet();

    ValueFloat dofPointX();

    ValueFloat dofPointY();

    ValueFloat dofPointZ();

    /** Id of the film replay the point focus follows, or an empty string. */
    ValueString dofEntityId();

    /** The keyframe channels that can drive the values above, or null. */
    DofTracks dofTracks();

    ValueBoolean dofTilt();

    ValueInt dofTiltMode();

    ValueFloat dofTiltOffset();

    ValueBoolean dofTiltShift();

    ValueBoolean dofTiltFocus();

    ValueBoolean dofTiltShow();

    ValueFloat dofTiltShiftX();

    ValueFloat dofTiltShiftY();

    ValueFloat dofTiltAngle();

    ValueFloat dofTiltX0();

    ValueFloat dofTiltY0();

    ValueFloat dofTiltX1();

    ValueFloat dofTiltY1();

    ValueFloat dofTiltX2();

    ValueFloat dofTiltY2();

    ValueFloat dofTiltX3();

    ValueFloat dofTiltY3();
}
