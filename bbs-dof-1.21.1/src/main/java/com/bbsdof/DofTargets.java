package com.bbsdof;

import mchorse.bbs_mod.camera.clips.overwrite.IdleClip;
import mchorse.bbs_mod.camera.clips.overwrite.KeyframeClip;
import mchorse.bbs_mod.camera.clips.overwrite.PathClip;
import mchorse.bbs_mod.utils.clips.Clip;

/**
 * Which clips carry depth of field.
 *
 * <p>Only the clips that overwrite the whole camera (and therefore decide what
 * the shot is) get the properties. Modifier clips just bend an existing camera
 * and the misc clips (audio, image, subtitle...) don't move it at all — showing
 * a lens section on those would be noise. {@code DollyClip} extends
 * {@code IdleClip}, so it is covered through it.</p>
 */
public class DofTargets
{
    public static boolean supports(Object clip)
    {
        return clip instanceof IdleClip || clip instanceof PathClip || clip instanceof KeyframeClip;
    }

    public static boolean supportsClip(Clip clip)
    {
        return supports(clip);
    }
}
