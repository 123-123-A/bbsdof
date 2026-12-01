package com.bbsdof.client;

import mchorse.bbs_mod.BBSMod;
import mchorse.bbs_mod.api.BBSAddonMod;
import mchorse.bbs_mod.api.BBSApi;
import mchorse.bbs_mod.api.Subscribe;
import mchorse.bbs_mod.api.client.events.RegisterL10nEvent;
import mchorse.bbs_mod.l10n.L10n;
import mchorse.bbs_mod.resources.Link;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Client entry point of the addon.
 *
 * <p>BBS instantiates it before it posts any client-side event, so subscribing
 * here is enough to receive {@link RegisterL10nEvent} and get the section's
 * labels translated.</p>
 */
public class BBSDofClientAddon implements BBSAddonMod
{
    public BBSDofClientAddon()
    {
        BBSApi.requireVersion("bbsdof", 1);

        BBSMod.events.register(this);
    }

    @Subscribe
    public void onRegisterL10n(RegisterL10nEvent event)
    {
        event.l10n.register((language) ->
        {
            if (!L10n.DEFAULT_LANGUAGE.equals(language) && !"zh_cn".equals(language))
            {
                return Collections.emptyList();
            }

            List<Link> links = new ArrayList<>();

            links.add(new Link("bbsdof", "strings/" + language + ".json"));

            return links;
        });
    }
}
