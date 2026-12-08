package com.customskin.net;

import com.customskin.CustomSkinMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Сервер -> клиенты: скин игрока (пустой массив = вернуть обычный скин). */
public record SkinSyncPayload(UUID player, byte[] png, boolean slim) implements CustomPacketPayload {
    public static final Type<SkinSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CustomSkinMod.MOD_ID, "skin_sync"));

    public static final StreamCodec<ByteBuf, SkinSyncPayload> CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, SkinSyncPayload::player,
            ByteBufCodecs.byteArray(SkinUploadPayload.MAX_BYTES), SkinSyncPayload::png,
            ByteBufCodecs.BOOL, SkinSyncPayload::slim,
            SkinSyncPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
