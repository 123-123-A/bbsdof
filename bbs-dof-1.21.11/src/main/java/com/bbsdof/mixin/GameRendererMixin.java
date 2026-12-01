package com.bbsdof.mixin;

import com.bbsdof.client.DofRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs the depth of field pass while the world is still in the framebuffer.
 *
 * <p>{@code GameRenderer#renderWorld} ends by clearing the depth attachment to
 * 1.0 before drawing the first person hand, so anything hooked on its return
 * (or on BBS' {@code onWorldRenderEnd}, which sits there) sees an empty depth
 * buffer and cannot tell near from far. Hooking the depth clear itself is the
 * last moment both the world colour and the world depth are still present.</p>
 *
 * <p>Drawing here also keeps the hand, the BBS overlays and the whole HUD out
 * of the blur, which is what a real camera does: the lens only sees the world.</p>
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin
{
    @Inject(
        method = "renderWorld",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/CommandEncoder;clearDepthTexture(Lcom/mojang/blaze3d/textures/GpuTexture;D)V",
            ordinal = 0
        )
    )
    private void bbsdof$renderDof(RenderTickCounter tickCounter, CallbackInfo ci)
    {
        DofRenderer.render();
    }
}
