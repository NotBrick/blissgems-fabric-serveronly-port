package com.notbrick.blissgems;

import java.nio.charset.StandardCharsets;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** Same channels and byte layout as the plugin (Java DataOutput strings). */
final class Network {
    record Ability(String slot) implements CustomPacketPayload {
        static final Type<Ability> TYPE = new Type<>(Identifier.fromNamespaceAndPath("blissgems", "ability"));
        static final StreamCodec<RegistryFriendlyByteBuf, Ability> CODEC = StreamCodec.of(
                (buf, value) -> writeString(buf, value.slot()),
                buf -> new Ability(buf.readCharSequence(buf.readUnsignedShort(), StandardCharsets.UTF_8).toString()));

        @Override
        public Type<Ability> type() {
            return TYPE;
        }
    }

    record GemData(String gem, int tier, int energy) implements CustomPacketPayload {
        static final Type<GemData> TYPE = new Type<>(Identifier.fromNamespaceAndPath("blissgems", "gemdata"));
        static final StreamCodec<RegistryFriendlyByteBuf, GemData> CODEC = StreamCodec.of(
                (buf, value) -> {
                    writeString(buf, value.gem());
                    buf.writeInt(value.tier());
                    buf.writeInt(value.energy());
                },
                buf -> new GemData(buf.readCharSequence(buf.readUnsignedShort(), StandardCharsets.UTF_8).toString(),
                        buf.readInt(), buf.readInt()));

        @Override
        public Type<GemData> type() {
            return TYPE;
        }
    }

    private static void writeString(RegistryFriendlyByteBuf buf, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        buf.writeShort(bytes.length);
        buf.writeBytes(bytes);
    }

    static void register() {
        PayloadTypeRegistry.serverboundPlay().register(Ability.TYPE, Ability.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(GemData.TYPE, GemData.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Ability.TYPE, (payload, context) -> {
            Abilities.Slot slot = switch (payload.slot()) {
                case "main" -> Abilities.Slot.PRIMARY;
                case "secondary" -> Abilities.Slot.SECONDARY;
                case "tertiary" -> Abilities.Slot.TERTIARY;
                default -> null;
            };
            if (slot != null) {
                Abilities.use(context.player(), slot);
            }
        });
    }

    static void sendGemData(ServerPlayer player) {
        if (!ServerPlayNetworking.canSend(player, GemData.TYPE)) {
            return;
        }
        String id = GemItems.activeGem(player);
        String gem = id.isEmpty() ? "NONE" : id.substring(0, id.indexOf('_')).toUpperCase(java.util.Locale.ROOT);
        int tier = id.endsWith("_t2") ? 2 : 1;
        ServerPlayNetworking.send(player, new GemData(gem, tier, PlayerData.energy(player)));
    }
}
