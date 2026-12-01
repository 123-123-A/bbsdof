package com.bbsdof.mixin;

import com.bbsdof.client.DofState;
import mchorse.bbs_mod.camera.Camera;
import mchorse.bbs_mod.camera.controller.CameraController;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clears the per-frame lens state right before BBS applies the camera.
 *
 * <p>Every controller (including the free orbit one) goes through
 * {@code setup}, so this is the one place that reliably starts a frame — clips
 * then contribute while they are being applied.</p>
 */
@Mixin(CameraController.class)
public abstract class CameraControllerMixin
{
    @Inject(method = "setup", at = @At("HEAD"))
    private void bbsdof$resetState(Camera camera, float transition, CallbackInfo ci)
    {
        DofState.reset();
    }
}
