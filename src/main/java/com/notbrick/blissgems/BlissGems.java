package com.notbrick.blissgems;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class BlissGems implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("BlissGems");

    @Override
    public void onInitialize() {
        Config.load();
        GemItems.load();
        Network.register();
        // First, so a locked item is refused before any other handler acts on the click.
        Gems.WEALTH.register();
        Protection.register();
        Clicks.register();
        Lifecycle.register();
        Events.register();
        Gems.ASTRA.register();
        Combat.register();
        Stun.register();
        Progress.register();
        Gems.RELICS.register();
        Gems.RITES.register();
        Gems.FLUX.register();
        Gems.WEALTH.registerDiscount();
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> BlissCommands.register(dispatcher));

        ServerLifecycleEvents.SERVER_STARTED.register(PlayerData::load);
        ServerLifecycleEvents.SERVER_STARTED.register(Recipes::apply);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (Config.getBoolean("auto-update.enabled", true) && Updater.currentBuild() > 0) {
                Updater.check(message -> LOG.info(message));
            }
        });
    }
}
