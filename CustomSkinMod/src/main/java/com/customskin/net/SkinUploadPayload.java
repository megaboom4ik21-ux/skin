package com.customskin.net;

import com.customskin.CustomSkinMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Клиент -> сервер: PNG 64x64 со скином (пустой массив = убрать скин). */
public record SkinUploadPayload(byte[] png, boolean slim) implements CustomPacketPayload {
    public static final int MAX_BYTES = 30000;

    public static final Type<SkinUploadPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CustomSkinMod.MOD_ID, "skin_upload"));

    public static final StreamCodec<ByteBuf, SkinUploadPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.byteArray(MAX_BYTES), SkinUploadPayload::png,
            ByteBufCodecs.BOOL, SkinUploadPayload::slim,
            SkinUploadPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
