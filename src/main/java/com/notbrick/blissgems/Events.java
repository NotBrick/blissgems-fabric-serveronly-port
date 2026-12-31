package com.notbrick.blissgems;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/** Feeds game events to the gems. */
public final class Events {
    static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Scheduler.tick();
            Stun.tick();
            int tick = server.getTickCount();
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                Stun.tick(player);
                for (Gem gem : Gems.all()) {
                    gem.tick(player);
                }
                if (tick % Gems.passiveInterval() == 0) {
                    passives(player);
                }
                if (tick % 10 == 0) {
                    DragonEgg.tick(player);
                    Hud.show(player);
                }
                if (tick % 5 == 0) {
                    Enchants.tick(player);
                }
                if (tick % 40 == 0) {
                    Ownership.stamp(player);
                }
                if (tick % 20 == 0) {
                    GemItems.refresh(player);
                    ItemPowers.held(player);
                    Network.sendGemData(player);
                }
            }
            if (tick % 20 == 0) {
                PlayerData.saveIfDirty();
            }
        });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer player) {
                for (Gem gem : Gems.all()) {
                    if (gem.cancelsDamage(player, source, amount)) {
                        return false;
                    }
                }
            }
            return true;
        });

        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (!blocked && source.getEntity() instanceof ServerPlayer attacker
                    && source.getDirectEntity() == attacker && entity != attacker) {
                for (Gem gem : Gems.all()) {
                    gem.onHit(attacker, entity);
                }
            }
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity.getKillCredit() instanceof ServerPlayer killer && killer != entity) {
                for (Gem gem : Gems.all()) {
                    gem.onKill(killer, entity);
                }
            }
        });

        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> {
            if (Gems.FIRE.isScorched(level, pos)) {
                if (player instanceof ServerPlayer serverPlayer) {
                    Fx.tell(serverPlayer, "\u00a7c\u00a7oThis block is scorched and cannot be broken!");
                }
                return false;
            }
            return true;
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer player = handler.getPlayer();
            leave(player);
            Clicks.leave(player);
            Enchants.stripAll(player);
        });

        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (Displays.isStale(entity)) {
                Scheduler.later(1, entity::discard);
            }
        });

        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            Gems.all().forEach(gem -> gem.stop(server));
            Displays.clear();
            Abilities.clear();
            ItemPowers.clear();
            Rituals.clear();
            Stun.clear();
            Scheduler.clear();
            PlayerData.save();
        });
    }

    static void leave(ServerPlayer player) {
        for (Gem gem : Gems.all()) {
            gem.leave(player);
        }
        Abilities.leave(player);
        Stun.leave(player);
    }

    private static void passives(ServerPlayer player) {
        String id = Gems.passiveGem(player);
        if (id.isEmpty() || !player.isAlive() || !Gems.passivesActive(player)) {
            return;
        }
        String type = GemItems.type(id);
        int tier = Gems.tierOf(id);
        Gem gem = Gems.get(type);
        if (gem != null) {
            gem.passive(player, tier);
        }
        extraEffects(player, type, tier);
    }

    /** passives.extra-effects in config.yml. */
    private static void extraEffects(ServerPlayer player, String type, int tier) {
        for (java.util.Map<String, String> entry : Config.getMaps("passives.extra-effects." + type + ".t" + tier)) {
            String effect = entry.get("type");
            if (effect == null) {
                continue;
            }
            int level = 1;
            try {
                level = Integer.parseInt(entry.getOrDefault("level", "1"));
            } catch (NumberFormatException ignored) {
                // Keep level 1.
            }
            Fx.effect(player, effectId(effect), Gems.passiveInterval() + 10, Math.max(0, level - 1), true, false);
        }
    }

    /** Accepts both vanilla ids and the old Bukkit names. */
    private static String effectId(String name) {
        String id = name.toLowerCase(java.util.Locale.ROOT);
        return switch (id) {
            case "slow" -> "slowness";
            case "fast_digging" -> "haste";
            case "slow_digging" -> "mining_fatigue";
            case "increase_damage" -> "strength";
            case "jump" -> "jump_boost";
            case "confusion" -> "nausea";
            case "damage_resistance" -> "resistance";
            case "heal" -> "instant_health";
            case "harm" -> "instant_damage";
            default -> id;
        };
    }

    /** Called from the damage mixin with the amount before armour. */
    public static float damage(LivingEntity victim, DamageSource source, float amount) {
        if (source.getEntity() instanceof ServerPlayer attacker && attacker != victim) {
            for (Gem gem : Gems.all()) {
                amount = gem.outgoing(attacker, victim, source, amount);
            }
        }
        if (source.getEntity() instanceof ServerPlayer attacker && attacker != victim) {
            amount = ItemPowers.hit(attacker, victim, source, amount);
        }
        if (victim instanceof ServerPlayer player) {
            for (Gem gem : Gems.all()) {
                amount = gem.incoming(player, source, amount);
            }
        }
        return Combat.damage(victim, source, amount);
    }
}
