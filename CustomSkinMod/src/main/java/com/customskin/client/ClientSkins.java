package com.customskin.client;

import com.customskin.CustomSkinMod;
import com.customskin.net.SkinSyncPayload;
import com.customskin.net.SkinUploadPayload;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Клиентское хранилище скинов игроков. Для каждого игрока с загруженным скином создаётся DynamicTexture,
 * а в его PlayerInfo подменяется поставщик скина (поэтому скин меняется везде: в мире, от первого лица,
 * в списке игроков и в инвентаре). Плащ и элитры остаются оригинальными.
 */
public final class ClientSkins {
    private static final Logger LOGGER = LogUtils.getLogger();

    private record Entry(ResourceLocation location, DynamicTexture texture, boolean slim, int hash) {}

    private static final Map<UUID, Entry> ENTRIES = new HashMap<>();
    private static final List<Entry> TO_RELEASE = new ArrayList<>();

    private static Field supplierField;
    private static boolean fieldSearched;
    private static boolean ownSlim;

    /** Тиков до автоматической загрузки сохранённого скина после входа в мир. */
    static int pendingAutoLoad;

    private ClientSkins() {}

    // ------------------------------------------------------------------ получение с сервера
    public static void receive(SkinSyncPayload payload) {
        Minecraft.getInstance().execute(() -> {
            if (payload.png().length == 0) {
                remove(payload.player());
            } else {
                apply(payload.player(), payload.png(), payload.slim());
            }
        });
    }

    // ------------------------------------------------------------------ свой скин
    public static boolean isOwnSlim() {
        return ownSlim;
    }

    public static void setOwn(byte[] png, boolean slim, boolean persist) {
        Minecraft mc = Minecraft.getInstance();
        ownSlim = slim;
        if (mc.player != null) {
            apply(mc.player.getUUID(), png, slim);
        }
        if (persist) {
            save(png, slim);
        }
        send(png, slim);
    }

    public static void resetOwn() {
        Minecraft mc = Minecraft.getInstance();
        try {
            Files.deleteIfExists(dir().resolve("skin.png"));
            Files.deleteIfExists(dir().resolve("skin.txt"));
        } catch (IOException e) {
            LOGGER.warn("Could not delete saved skin", e);
        }
        if (mc.player != null) {
            remove(mc.player.getUUID());
        }
        send(new byte[0], false);
    }

    /** Загружает сохранённый скин и отправляет его на сервер (вызывается после входа в мир). */
    static void autoLoad() {
        Path png = dir().resolve("skin.png");
        if (!Files.exists(png)) return;
        try {
            byte[] bytes = Files.readAllBytes(png);
            boolean slim = Files.exists(dir().resolve("skin.txt"))
                    && Files.readString(dir().resolve("skin.txt")).contains("slim=true");
            setOwn(bytes, slim, false);
        } catch (IOException e) {
            LOGGER.warn("Could not load saved skin", e);
        }
    }

    private static Path dir() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("customskin");
    }

    private static void save(byte[] png, boolean slim) {
        try {
            Files.createDirectories(dir());
            Files.write(dir().resolve("skin.png"), png);
            Files.writeString(dir().resolve("skin.txt"), "slim=" + slim, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Could not save skin", e);
        }
    }

    private static void send(byte[] png, boolean slim) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null || png.length > SkinUploadPayload.MAX_BYTES) return;
        try {
            PacketDistributor.sendToServer(new SkinUploadPayload(png, slim));
        } catch (Throwable t) {
            // сервер без мода: скин виден только вам
            LOGGER.info("Server does not support Custom Skin, skin is local only");
        }
    }

    // ------------------------------------------------------------------ текстуры
    private static void apply(UUID uuid, byte[] png, boolean slim) {
        int hash = Arrays.hashCode(png) * 31 + (slim ? 1 : 0);
        Entry old = ENTRIES.get(uuid);
        if (old != null && old.hash == hash) return;

        NativeImage image;
        try {
            image = NativeImage.read(new ByteArrayInputStream(png));
        } catch (IOException e) {
            LOGGER.warn("Bad skin image received", e);
            return;
        }
        if (image.getWidth() != 64 || image.getHeight() != 64) {
            image.close();
            return;
        }
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(CustomSkinMod.MOD_ID,
                "skins/" + uuid.toString().replace("-", "") + "_" + Integer.toHexString(hash));
        DynamicTexture texture = new DynamicTexture(image);
        Minecraft.getInstance().getTextureManager().register(location, texture);
        if (old != null) TO_RELEASE.add(old);
        ENTRIES.put(uuid, new Entry(location, texture, slim, hash));
    }

    private static void remove(UUID uuid) {
        Entry old = ENTRIES.remove(uuid);
        if (old != null) TO_RELEASE.add(old);
    }

    /** При выходе из мира: освободить все текстуры. */
    public static void clearAll() {
        Minecraft mc = Minecraft.getInstance();
        for (Entry e : ENTRIES.values()) mc.getTextureManager().release(e.location);
        ENTRIES.clear();
        for (Entry e : TO_RELEASE) mc.getTextureManager().release(e.location);
        TO_RELEASE.clear();
    }

    // ------------------------------------------------------------------ подмена скина в PlayerInfo
    private static final class Override implements Supplier<PlayerSkin> {
        final Supplier<PlayerSkin> original;
        volatile Entry entry;

        Override(Supplier<PlayerSkin> original, Entry entry) {
            this.original = original;
            this.entry = entry;
        }

        @Override
        public PlayerSkin get() {
            PlayerSkin base = original.get();
            Entry e = entry;
            return new PlayerSkin(e.location, null, base.capeTexture(), base.elytraTexture(),
                    e.slim ? PlayerSkin.Model.SLIM : PlayerSkin.Model.WIDE, true);
        }
    }

    /** Вызывается каждый клиентский тик. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientPacketListener connection = mc.getConnection();
        if (connection != null && field() != null) {
            for (PlayerInfo info : connection.getOnlinePlayers()) {
                Supplier<PlayerSkin> current = getSupplier(info);
                if (current == null) continue;
                Entry entry = ENTRIES.get(info.getProfile().getId());
                if (entry != null) {
                    if (current instanceof Override o) {
                        o.entry = entry;
                    } else {
                        setSupplier(info, new Override(current, entry));
                    }
                } else if (current instanceof Override o) {
                    setSupplier(info, o.original);
                }
            }
        }
        if (!TO_RELEASE.isEmpty()) {
            for (Entry e : TO_RELEASE) mc.getTextureManager().release(e.location);
            TO_RELEASE.clear();
        }
    }

    public static boolean isWorking() {
        return field() != null;
    }

    @SuppressWarnings("unchecked")
    private static Supplier<PlayerSkin> getSupplier(PlayerInfo info) {
        try {
            return (Supplier<PlayerSkin>) field().get(info);
        } catch (Exception e) {
            return null;
        }
    }

    private static void setSupplier(PlayerInfo info, Supplier<PlayerSkin> value) {
        try {
            field().set(info, value);
        } catch (Exception e) {
            LOGGER.warn("Could not override player skin", e);
        }
    }

    /** Ищем поле-поставщик скина в PlayerInfo по типу (а не по имени), чтобы не зависеть от маппингов. */
    private static Field field() {
        if (!fieldSearched) {
            fieldSearched = true;
            for (Field f : PlayerInfo.class.getDeclaredFields()) {
                if (f.getType() == Supplier.class && !Modifier.isStatic(f.getModifiers())) {
                    try {
                        f.setAccessible(true);
                        supplierField = f;
                    } catch (Exception e) {
                        LOGGER.error("Cannot access PlayerInfo skin field", e);
                    }
                    break;
                }
            }
            if (supplierField == null) {
                LOGGER.error("Custom Skin: PlayerInfo skin supplier field not found; skins will not be replaced");
            }
        }
        return supplierField;
    }

    static Component brokenMessage() {
        return Component.translatable("gui.customskin.broken");
    }
}
