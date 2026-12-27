package com.notbrick.blissgems;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Carrying the Dragon Egg: shorter gem cooldowns and extra hearts. */
final class DragonEgg {
    private static final Identifier HEARTS = Identifier.fromNamespaceAndPath("blissgems", "dragon_egg");

    static boolean carried(ServerPlayer player) {
        // The cursor counts too, so moving the egg around the inventory does not drop the hearts.
        if (egg(player.containerMenu.getCarried())) {
            return true;
        }
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (egg(player.getInventory().getItem(slot))) {
                return true;
            }
        }
        return egg(player.getOffhandItem());
    }

    private static boolean egg(ItemStack stack) {
        return stack.is(Items.DRAGON_EGG);
    }

    static double cooldownMultiplier(ServerPlayer player) {
        return carried(player) ? Math.max(0, Config.getDouble("dragon-egg.cooldown-multiplier", 0.5)) : 1;
    }

    /** Adds or removes the extra hearts to match what the player is carrying. */
    static void tick(ServerPlayer player) {
        AttributeInstance health = player.getAttribute(Attributes.MAX_HEALTH);
        if (health == null || !player.isAlive()) {
            return;
        }
        boolean carried = carried(player);
        if (carried && !health.hasModifier(HEARTS)) {
            health.addTransientModifier(new AttributeModifier(HEARTS,
                    Config.getDouble("dragon-egg.bonus-health", 20.0), AttributeModifier.Operation.ADD_VALUE));
        } else if (!carried && health.hasModifier(HEARTS)) {
            health.removeModifier(HEARTS);
            if (player.getHealth() > player.getMaxHealth()) {
                player.setHealth(player.getMaxHealth());
            }
        }
    }
}
