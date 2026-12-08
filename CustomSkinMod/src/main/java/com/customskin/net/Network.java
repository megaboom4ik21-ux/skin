package com.customskin.net;

import com.customskin.client.ClientSkins;
import com.customskin.server.ServerSkins;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class Network {
    private Network() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        // optional(): можно заходить и на серверы без мода (свой скин будет виден только вам)
        PayloadRegistrar registrar = event.registrar("1").optional();

        registrar.playToServer(SkinUploadPayload.TYPE, SkinUploadPayload.CODEC, (payload, ctx) -> {
            if (ctx.player() instanceof ServerPlayer sp) {
                ServerSkins.handleUpload(sp, payload);
            }
        });

        registrar.playToClient(SkinSyncPayload.TYPE, SkinSyncPayload.CODEC,
                (payload, ctx) -> ClientSkins.receive(payload));
    }
}
