package com.bbsdof.mixin;

import com.bbsdof.client.DofRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Runs the depth of field pass at the last moment the world framebuffer still
 * holds what the world renderer wrote.
 *
 * <p>Vanilla {@code GameRenderer#renderWorld} clears the depth buffer right
 * before drawing the first person hand. Anything hooked after the method
 * returns (which is where BBS' own {@code onWorldRenderEnd} runs) only sees a
 * depth buffer full of 1.0, so the blur becomes uniform and the focus
 * parameters do nothing. Injecting in front of that clear keeps both the world
 * colour and the world depth available, while the hand, BBS' overlays and the
 * whole HUD stay sharp.</p>
 */
@Mixin(GameRenderer.class)
public class GameRendererMixin
{
    @Inject(
        method = "renderWorld",
        at = @At(
            value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;clear(IZ)V",
            ordinal = 0
        )
    )
    private void bbsdof$renderDof(RenderTickCounter tickCounter, CallbackInfo info)
    {
        DofRenderer.render();
    }
}
