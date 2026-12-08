package com.customskin.server;

import com.customskin.CustomSkinMod;
import com.customskin.net.SkinSyncPayload;
import com.customskin.net.SkinUploadPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Серверная часть: принимает скин от игрока, проверяет, что это PNG 64x64 небольшого размера,
 * и рассылает всем. Новым игрокам при входе отправляются все текущие скины.
 * Скины хранятся в памяти: клиент сам загружает свой сохранённый скин при каждом входе.
 */
@EventBusSubscriber(modid = CustomSkinMod.MOD_ID)
public final class ServerSkins {
    private record Data(byte[] png, boolean slim) {}

    private static final Map<UUID, Data> SKINS = new HashMap<>();
    private static final Map<UUID, Long> LAST_UPLOAD = new HashMap<>();
    private static final byte[] EMPTY = new byte[0];

    private ServerSkins() {}

    public static void handleUpload(ServerPlayer player, SkinUploadPayload payload) {
        UUID id = player.getUUID();
        long now = System.currentTimeMillis();
        Long last = LAST_UPLOAD.get(id);
        if (last != null && now - last < 1500) return; // защита от спама
        LAST_UPLOAD.put(id, now);

        byte[] png = payload.png();
        if (png.length == 0) {
            SKINS.remove(id);
            PacketDistributor.sendToAllPlayers(new SkinSyncPayload(id, EMPTY, false));
            return;
        }
        if (!isValidPng(png)) return;
        SKINS.put(id, new Data(png, payload.slim()));
        PacketDistributor.sendToAllPlayers(new SkinSyncPayload(id, png, payload.slim()));
    }

    /** PNG-подпись, блок IHDR и размер ровно 64x64. */
    private static boolean isValidPng(byte[] b) {
        if (b.length < 33 || b.length > SkinUploadPayload.MAX_BYTES) return false;
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        for (int i = 0; i < 8; i++) {
            if (b[i] != sig[i]) return false;
        }
        if (b[12] != 'I' || b[13] != 'H' || b[14] != 'D' || b[15] != 'R') return false;
        return readInt(b, 16) == 64 && readInt(b, 20) == 64;
    }

    private static int readInt(byte[] b, int off) {
        return ((b[off] & 255) << 24) | ((b[off + 1] & 255) << 16) | ((b[off + 2] & 255) << 8) | (b[off + 3] & 255);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer joining)) return;
        for (Map.Entry<UUID, Data> e : SKINS.entrySet()) {
            PacketDistributor.sendToPlayer(joining, new SkinSyncPayload(e.getKey(), e.getValue().png(), e.getValue().slim()));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        LAST_UPLOAD.remove(id);
        if (SKINS.remove(id) != null) {
            PacketDistributor.sendToAllPlayers(new SkinSyncPayload(id, EMPTY, false));
        }
    }
}
