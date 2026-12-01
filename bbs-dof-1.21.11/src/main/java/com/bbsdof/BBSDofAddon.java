package com.bbsdof;

import mchorse.bbs_mod.api.BBSAddonMod;
import mchorse.bbs_mod.api.BBSApi;
import mchorse.bbs_mod.api.Subscribe;
import mchorse.bbs_mod.api.events.RegisterSourcePacksEvent;

/**
 * Common entry point of the addon.
 *
 * <p>It only hands BBS a source pack so the language files in
 * {@code assets/bbsdof/assets} can be addressed as {@code bbsdof:...}. The rest
 * of the addon lives on the client.</p>
 */
public class BBSDofAddon implements BBSAddonMod
{
    public BBSDofAddon()
    {
        BBSApi.requireVersion("bbsdof", 1);
    }

    @Subscribe
    public void onRegisterSourcePacks(RegisterSourcePacksEvent event)
    {
        event.registerAddon("bbsdof", BBSDofAddon.class);
    }
}
