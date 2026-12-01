package com.bbsdof.mixin;

import com.bbsdof.IDofClip;
import com.bbsdof.client.ui.UIDofSection;
import mchorse.bbs_mod.ui.film.IUIClipsDelegate;
import mchorse.bbs_mod.ui.film.clips.UIClip;
import mchorse.bbs_mod.utils.clips.Clip;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Appends the lens section to the clip panels that carry the lens properties.
 *
 * <p>The injection runs after the concrete panel's constructor finished, so the
 * section sits at the bottom of BBS' own sections instead of in their middle.</p>
 */
@Mixin(UIClip.class)
public abstract class UIClipMixin
{
    @Inject(method = "<init>", at = @At("RETURN"))
    private void bbsdof$addDofSection(Clip clip, IUIClipsDelegate editor, CallbackInfo ci)
    {
        if (!(clip instanceof IDofClip dof) || dof.dofEnabled() == null)
        {
            return;
        }

        UIClip<?> self = (UIClip<?>) (Object) this;

        self.panels.add(new UIDofSection(clip, editor));
    }
}
