package dev.xoperr.blissgems;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class BlissGems implements ModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("BlissGems");

    @Override
    public void onInitialize() {
        Settings.load();
        GemItems.load();
        Network.register();
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> BlissCommands.register(dispatcher));

        ServerLifecycleEvents.SERVER_STARTED.register(PlayerData::load);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            PlayerData.save();
            Scheduler.clear();
            PuffGem.clear();
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> PuffGem.leave(handler.getPlayer()));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Scheduler.tick();
            boolean everySecond = server.getTickCount() % 20 == 0;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                PuffGem.tick(player);
                if (everySecond) {
                    GemItems.refresh(player);
                    Abilities.showCooldowns(player);
                    Network.sendGemData(player);
                }
            }
            if (everySecond) {
                PlayerData.saveIfDirty();
            }
        });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof ServerPlayer player && PuffGem.cancelsDamage(player, source)));

        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (!blocked && entity instanceof ServerPlayer victim
                    && source.getDirectEntity() instanceof ServerPlayer attacker) {
                PuffGem.onHit(attacker, victim);
            }
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof ServerPlayer victim)) {
                return;
            }
            PlayerData.addEnergy(victim, -Settings.getInt("energy.loss-on-death"));
            if (source.getEntity() instanceof ServerPlayer killer && killer != victim) {
                PlayerData.addEnergy(killer, Settings.getInt("energy.gain-on-kill"));
            }
        });
    }
}
