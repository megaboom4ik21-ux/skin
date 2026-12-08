package com.customskin.client;

import com.customskin.CustomSkinMod;
import com.customskin.net.SkinUploadPayload;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.awt.FileDialog;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Окно /skin: выбрать файл, перетащить картинку в окно игры или вставить путь. */
public class SkinScreen extends Screen {
    private static int previewCounter;

    private EditBox pathBox;
    private Button applyButton;

    private SkinImageProcessor.Mode mode = SkinImageProcessor.Mode.AUTO;
    private boolean slim = ClientSkins.isOwnSlim();
    private BufferedImage source;
    private byte[] png;
    private boolean photo;
    private ResourceLocation previewLoc;
    private Component status = Component.empty();
    private int statusColor = 0xFFFFFF;
    private boolean dialogOpen;

    public SkinScreen() {
        super(Component.translatable("gui.customskin.title"));
    }

    @Override
    protected void init() {
        int cx = this.width / 2;

        pathBox = new EditBox(this.font, cx - 160, 44, 250, 20, Component.empty());
        pathBox.setMaxLength(512);
        pathBox.setHint(Component.translatable("gui.customskin.path_hint"));
        addRenderableWidget(pathBox);
        addRenderableWidget(Button.builder(Component.translatable("gui.customskin.load"), b -> loadFromBox())
                .bounds(cx + 95, 44, 65, 20).build());

        addRenderableWidget(Button.builder(Component.translatable("gui.customskin.browse"), b -> browse())
                .bounds(cx - 160, 70, 155, 20).build());
        addRenderableWidget(Button.builder(modeText(), b -> {
            SkinImageProcessor.Mode[] all = SkinImageProcessor.Mode.values();
            mode = all[(mode.ordinal() + 1) % all.length];
            b.setMessage(modeText());
            if (source != null) reprocess();
        }).bounds(cx + 5, 70, 155, 20).build());

        addRenderableWidget(Button.builder(armsText(), b -> {
            slim = !slim;
            b.setMessage(armsText());
        }).bounds(cx - 160, 96, 155, 20).build());

        int by = this.height - 28;
        applyButton = addRenderableWidget(Button.builder(Component.translatable("gui.customskin.apply"), b -> apply())
                .bounds(cx - 160, by, 100, 20).build());
        applyButton.active = png != null;
        addRenderableWidget(Button.builder(Component.translatable("gui.customskin.reset"), b -> {
            ClientSkins.resetOwn();
            setStatus(Component.translatable("gui.customskin.reset_done"), 0x55FF55);
        }).bounds(cx - 55, by, 100, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.customskin.close"), b -> onClose())
                .bounds(cx + 60, by, 100, 20).build());

        setInitialFocus(pathBox);
        if (!ClientSkins.isWorking()) {
            setStatus(ClientSkins.brokenMessage(), 0xFFAA00);
        }
    }

    private Component modeText() {
        return Component.translatable("gui.customskin.mode." + mode.name().toLowerCase());
    }

    private Component armsText() {
        return Component.translatable(slim ? "gui.customskin.arms.slim" : "gui.customskin.arms.wide");
    }

    private void setStatus(Component text, int color) {
        this.status = text;
        this.statusColor = color;
    }

    // ------------------------------------------------------------------ загрузка картинки
    /** Перетаскивание файла в окно игры. */
    @Override
    public void onFilesDrop(List<Path> paths) {
        if (!paths.isEmpty()) {
            loadFile(paths.get(0));
        }
    }

    private void loadFromBox() {
        String text = pathBox.getValue().trim();
        if (text.length() >= 2 && text.startsWith("\"") && text.endsWith("\"")) {
            text = text.substring(1, text.length() - 1);
        }
        if (text.isEmpty()) {
            setStatus(Component.translatable("gui.customskin.no_file"), 0xFF5555);
            return;
        }
        try {
            loadFile(Path.of(text));
        } catch (RuntimeException e) {
            setStatus(Component.translatable("gui.customskin.error_read"), 0xFF5555);
        }
    }

    private void loadFile(Path path) {
        try {
            source = SkinImageProcessor.read(path);
            pathBox.setValue(path.toString());
            reprocess();
            setStatus(Component.translatable("gui.customskin.loaded", path.getFileName().toString()), 0x55FF55);
        } catch (Exception | OutOfMemoryError e) {
            setStatus(Component.translatable("gui.customskin.error_read"), 0xFF5555);
        }
    }

    private void reprocess() {
        SkinImageProcessor.Result result = SkinImageProcessor.process(source, mode);
        photo = result.photo();
        png = SkinImageProcessor.toPng(result.image());
        updatePreview();
        if (applyButton != null) {
            applyButton.active = png.length <= SkinUploadPayload.MAX_BYTES;
        }
        if (png.length > SkinUploadPayload.MAX_BYTES) {
            setStatus(Component.translatable("gui.customskin.error_big"), 0xFF5555);
        }
    }

    /** Системное окно выбора файла (Windows/Linux). Запускается в отдельном потоке, чтобы не вешать игру. */
    private void browse() {
        if (dialogOpen) return;
        if (GraphicsEnvironment.isHeadless()) {
            setStatus(Component.translatable("gui.customskin.error_dialog"), 0xFFAA00);
            return;
        }
        dialogOpen = true;
        Minecraft mc = Minecraft.getInstance();
        Thread thread = new Thread(() -> {
            String chosen = null;
            boolean failed = false;
            try {
                FileDialog dialog = new FileDialog((Frame) null, "Select image", FileDialog.LOAD);
                dialog.setFile("*.png;*.jpg;*.jpeg;*.bmp;*.gif");
                dialog.setVisible(true);
                if (dialog.getFile() != null) {
                    chosen = dialog.getDirectory() + dialog.getFile();
                }
                dialog.dispose();
            } catch (Throwable t) {
                failed = true;
            }
            String result = chosen;
            boolean error = failed;
            mc.tell(() -> {
                dialogOpen = false;
                if (error) {
                    setStatus(Component.translatable("gui.customskin.error_dialog"), 0xFFAA00);
                } else if (result != null) {
                    loadFile(Path.of(result));
                }
            });
        }, "customskin-file-dialog");
        thread.setDaemon(true);
        thread.start();
    }

    private void apply() {
        if (png == null) {
            setStatus(Component.translatable("gui.customskin.no_file"), 0xFF5555);
            return;
        }
        ClientSkins.setOwn(png, slim, true);
        setStatus(Component.translatable("gui.customskin.applied"), 0x55FF55);
    }

    // ------------------------------------------------------------------ предпросмотр
    private void updatePreview() {
        releasePreview();
        try {
            NativeImage image = NativeImage.read(new ByteArrayInputStream(png));
            previewLoc = ResourceLocation.fromNamespaceAndPath(CustomSkinMod.MOD_ID, "preview/" + (previewCounter++));
            Minecraft.getInstance().getTextureManager().register(previewLoc, new DynamicTexture(image));
        } catch (IOException e) {
            previewLoc = null;
        }
    }

    private void releasePreview() {
        if (previewLoc != null) {
            Minecraft.getInstance().getTextureManager().release(previewLoc);
            previewLoc = null;
        }
    }

    @Override
    public void removed() {
        releasePreview();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int cx = this.width / 2;
        g.drawCenteredString(this.font, this.title, cx, 20, 0xFFFFFF);

        int size = 112;
        int top = 126;
        int ax = cx - 160;
        g.fill(ax - 2, top - 2, ax + size + 2, top + size + 2, 0xFF666666);
        g.fill(ax, top, ax + size, top + size, 0xFF202020);
        if (previewLoc != null) {
            g.blit(previewLoc, ax, top, size, size, 0f, 0f, 64, 64, 64, 64);
            Component kind = Component.translatable(photo ? "gui.customskin.kind.photo" : "gui.customskin.kind.skin");
            g.drawString(this.font, kind, ax, top + size + 5, 0xAAAAAA);
        } else {
            g.drawCenteredString(this.font, Component.translatable("gui.customskin.drop1"), ax + size / 2, top + size / 2 - 10, 0xAAAAAA);
            g.drawCenteredString(this.font, Component.translatable("gui.customskin.drop2"), ax + size / 2, top + size / 2 + 2, 0xAAAAAA);
        }

        if (this.minecraft != null && this.minecraft.player != null) {
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, cx + 10, top, cx + 160, top + size, 45, 0.0625F,
                    mouseX, mouseY, this.minecraft.player);
        }
        g.drawCenteredString(this.font, status, cx, this.height - 44, statusColor);
    }
}
