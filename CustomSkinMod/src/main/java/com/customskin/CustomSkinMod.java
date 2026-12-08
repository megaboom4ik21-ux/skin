package com.customskin;

import com.customskin.net.Network;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

/**
 * Custom Skin: команда /skin открывает окно выбора картинки, скин меняется и синхронизируется
 * со всеми игроками через сервер (нужен мод и на сервере, и у игроков).
 */
@Mod(CustomSkinMod.MOD_ID)
public class CustomSkinMod {
    public static final String MOD_ID = "customskin";

    public CustomSkinMod(IEventBus modBus) {
        modBus.addListener(Network::register);
    }
}
