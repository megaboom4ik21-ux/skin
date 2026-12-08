package com.customskin.client;

import com.customskin.CustomSkinMod;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

@EventBusSubscriber(modid = CustomSkinMod.MOD_ID, value = Dist.CLIENT)
public final class ClientEvents {
    private ClientEvents() {}

    /** /skin — клиентская команда: работает в выживании, права оператора не нужны. */
    @SubscribeEvent
    public static void onCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("skin")
                .executes(ctx -> {
                    // чат закрывается после команды, поэтому открываем окно на следующем тике
                    Minecraft mc = Minecraft.getInstance();
                    mc.tell(() -> mc.setScreen(new SkinScreen()));
                    return 1;
                })
                .then(Commands.literal("reset").executes(ctx -> {
                    ClientSkins.resetOwn();
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player != null) {
                        mc.player.displayClientMessage(Component.translatable("gui.customskin.reset_done"), false);
                    }
                    return 1;
                })));
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        ClientSkins.pendingAutoLoad = 60; // даём серверу время завершить вход
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientSkins.pendingAutoLoad = 0;
        ClientSkins.clearAll();
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (ClientSkins.pendingAutoLoad > 0 && mc.player != null && --ClientSkins.pendingAutoLoad == 0) {
            ClientSkins.autoLoad();
        }
        ClientSkins.tick();
    }
}
