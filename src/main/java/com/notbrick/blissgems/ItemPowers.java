package com.notbrick.blissgems;

import com.notbrick.blissgems.mixin.EntityAccessor;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

/** The combat and held powers that items.yml gives an item. */
final class ItemPowers {
    private static final EquipmentSlot[] WORN = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    /** Player and item id to the game time it can strike again. */
    private static final Map<String, Long> READY = new HashMap<>();

    static void held(ServerPlayer player) {
        for (EquipmentSlot slot : WORN) {
            var def = GemItems.definition(GemItems.idOf(player.getItemBySlot(slot)));
            if (def == null) {
                continue;
            }
            for (var effect : def.heldEffects()) {
                if (effect.level() > 0) {
                    Fx.effect(player, effect.id(), 50, effect.level() - 1, true, false);
                }
            }
        }
    }

    static float hit(ServerPlayer attacker, LivingEntity victim, DamageSource source, float amount) {
        // Real melee swings that can land: not arrows, ability damage or hits during immunity frames.
        if (source.getDirectEntity() != attacker || Fx.abilityDamage
                || ((EntityAccessor) victim).blissgems$invulnerableTime() > 10) {
            return amount;
        }
        String id = GemItems.idOf(attacker.getMainHandItem());
        var def = GemItems.definition(id);
        if (def == null) {
            return amount;
        }
        if (def.hitCooldown() > 0) {
            String key = attacker.getUUID() + id;
            long now = attacker.level().getGameTime();
            long ready = READY.getOrDefault(key, 0L);
            if (ready > now) {
                Hud.send(attacker, "\u00a7c" + def.name() + " \u00a7ccooldown: \u00a7e" + ((ready - now) / 20 + 1)
                        + "s remaining!");
                Fx.soundTo(attacker, "item.shield.block", 0.8, 0.8);
                return 1;
            }
            READY.put(key, now + def.hitCooldown() * 20L);
            Hud.send(attacker, "\u00a76\u26a1 " + def.name() + " \u00a76strike! \u00a77(" + def.hitCooldown()
                    + "s cooldown)");
            Fx.sound(attacker, "block.anvil.land", 0.6, 1.5);
        }
        for (var effect : def.hitEffects()) {
            if (effect.level() > 0 && !Fx.trusted(attacker, victim)) {
                Fx.effect(victim, effect.id(), effect.seconds() * 20, effect.level() - 1, false, true);
            }
        }
        return amount + (float) def.bonusDamage();
    }

    static void clear() {
        READY.clear();
    }
}
