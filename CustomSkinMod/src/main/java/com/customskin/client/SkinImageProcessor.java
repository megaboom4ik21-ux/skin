package com.customskin.client;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Превращает любую картинку в скин Minecraft 64x64.
 *  - картинка уже похожа на скин (64x64, 64x32 и кратные им размеры) -> используется как скин;
 *  - любая другая картинка -> "фото на персонаже": изображение накладывается на лицо, тело, руки и ноги.
 * Не зависит от классов Minecraft (можно проверять отдельно).
 */
public final class SkinImageProcessor {
    public enum Mode { AUTO, SKIN, PHOTO }

    public record Result(BufferedImage image, boolean photo) {}

    private SkinImageProcessor() {}

    public static BufferedImage read(Path file) throws IOException {
        BufferedImage img = ImageIO.read(file.toFile());
        if (img == null) throw new IOException("Unsupported image format");
        if ((long) img.getWidth() * img.getHeight() > 100_000_000L) throw new IOException("Image too large");
        return img;
    }

    public static Result process(BufferedImage src, Mode mode) {
        int w = src.getWidth();
        int h = src.getHeight();
        boolean skinLike = (w == h && w % 64 == 0) || (w == 2 * h && w % 64 == 0);
        boolean photo = mode == Mode.PHOTO || (mode == Mode.AUTO && !skinLike);
        BufferedImage out;
        if (photo) {
            out = photoSkin(src);
        } else if (w == 2 * h) {
            out = fromLegacy(resize(src, 64, 32));
        } else {
            out = opaqueBase(resize(src, 64, 64));
        }
        return new Result(out, photo);
    }

    public static byte[] toPng(BufferedImage img) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(img, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ масштабирование
    /** Усреднение по площади при уменьшении, ближайший пиксель при увеличении. */
    public static BufferedImage resize(BufferedImage src, int tw, int th) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        BufferedImage out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < th; y++) {
            int sy0 = (int) ((long) y * sh / th);
            int sy1 = Math.max(sy0 + 1, (int) ((long) (y + 1) * sh / th));
            for (int x = 0; x < tw; x++) {
                int sx0 = (int) ((long) x * sw / tw);
                int sx1 = Math.max(sx0 + 1, (int) ((long) (x + 1) * sw / tw));
                long a = 0, r = 0, g = 0, b = 0;
                int n = 0;
                for (int sy = sy0; sy < sy1; sy++) {
                    for (int sx = sx0; sx < sx1; sx++) {
                        int p = src.getRGB(sx, sy);
                        int pa = p >>> 24;
                        a += pa;
                        r += (long) ((p >> 16) & 255) * pa;
                        g += (long) ((p >> 8) & 255) * pa;
                        b += (long) (p & 255) * pa;
                        n++;
                    }
                }
                int oa = (int) (a / n);
                int or = a == 0 ? 0 : (int) (r / a);
                int og = a == 0 ? 0 : (int) (g / a);
                int ob = a == 0 ? 0 : (int) (b / a);
                out.setRGB(x, y, (oa << 24) | (or << 16) | (og << 8) | ob);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ обычные скины
    /** Старый формат 64x32 -> 64x64 (как делает сама игра: левые конечности = зеркало правых). */
    private static BufferedImage fromLegacy(BufferedImage in) {
        BufferedImage out = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 64; x++) {
                out.setRGB(x, y, in.getRGB(x, y));
            }
        }
        copyRect(out, 4, 16, 16, 32, 4, 4);
        copyRect(out, 8, 16, 16, 32, 4, 4);
        copyRect(out, 0, 20, 24, 32, 4, 12);
        copyRect(out, 4, 20, 16, 32, 4, 12);
        copyRect(out, 8, 20, 8, 32, 4, 12);
        copyRect(out, 12, 20, 16, 32, 4, 12);
        copyRect(out, 44, 16, -8, 32, 4, 4);
        copyRect(out, 48, 16, -8, 32, 4, 4);
        copyRect(out, 40, 20, 0, 32, 4, 12);
        copyRect(out, 44, 20, -8, 32, 4, 12);
        copyRect(out, 48, 20, -16, 32, 4, 12);
        copyRect(out, 52, 20, -8, 32, 4, 12);
        return opaqueBase(out);
    }

    private static void copyRect(BufferedImage img, int x, int y, int xOff, int yOff, int w, int h) {
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                img.setRGB(x + xOff + (w - 1 - i), y + yOff + j, img.getRGB(x + i, y + j));
            }
        }
    }

    /** Основные слои скина должны быть непрозрачными (иначе в теле появляются дыры). */
    private static BufferedImage opaqueBase(BufferedImage img) {
        opaque(img, 0, 0, 32, 16);
        opaque(img, 0, 16, 64, 32);
        opaque(img, 16, 48, 48, 64);
        return img;
    }

    private static void opaque(BufferedImage img, int x0, int y0, int x1, int y1) {
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                img.setRGB(x, y, img.getRGB(x, y) | 0xFF000000);
            }
        }
    }

    // ------------------------------------------------------------------ режим «фото на персонаже»
    // u, v, w, h, d  — часть модели в раскладке скина; sx, sy — её место на «холсте» 16x32 (вид спереди)
    private static final int[][] PHOTO_PARTS = {
            {0, 0, 8, 8, 8, 4, 0},      // голова
            {16, 16, 8, 12, 4, 4, 8},   // тело
            {40, 16, 4, 12, 4, 0, 8},   // правая рука (слева от зрителя)
            {32, 48, 4, 12, 4, 12, 8},  // левая рука
            {0, 16, 4, 12, 4, 4, 20},   // правая нога
            {16, 48, 4, 12, 4, 8, 20},  // левая нога
    };

    private static BufferedImage photoSkin(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        // обрезаем по центру до пропорции 1:2 (как фигура персонажа)
        int cw;
        int ch;
        if (w * 2L > h) {
            ch = h;
            cw = Math.max(1, h / 2);
        } else {
            cw = w;
            ch = Math.max(1, w * 2);
        }
        BufferedImage crop = src.getSubimage((w - cw) / 2, (h - ch) / 2, cw, ch);
        BufferedImage small = resize(crop, 16, 32);
        // прозрачные места заливаем светло-серым
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 16; x++) {
                int p = small.getRGB(x, y);
                int a = p >>> 24;
                int r = (((p >> 16) & 255) * a + 205 * (255 - a)) / 255;
                int g = (((p >> 8) & 255) * a + 205 * (255 - a)) / 255;
                int b = ((p & 255) * a + 205 * (255 - a)) / 255;
                small.setRGB(x, y, 0xFF000000 | (r << 16) | (g << 8) | b);
            }
        }

        BufferedImage out = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int[] p : PHOTO_PARTS) {
            int u = p[0], v = p[1], pw = p[2], ph = p[3], d = p[4], sx = p[5], sy = p[6];
            int avg = average(small, sx, sy, pw, ph);
            fill(out, u + d, v, pw, d, shade(avg, 1.10f));            // верх
            fill(out, u + d + pw, v, pw, d, shade(avg, 0.70f));       // низ
            fill(out, u, v + d, d, ph, shade(avg, 0.85f));            // бок
            fill(out, u + d + pw, v + d, d, ph, shade(avg, 0.85f));   // бок
            for (int y = 0; y < ph; y++) {
                for (int x = 0; x < pw; x++) {
                    out.setRGB(u + d + x, v + d + y, small.getRGB(sx + x, sy + y)); // спереди — картинка
                    out.setRGB(u + 2 * d + pw + x, v + d + y,
                            shade(small.getRGB(sx + pw - 1 - x, sy + y), 0.80f));     // сзади — зеркально, темнее
                }
            }
        }
        return out;
    }

    private static int average(BufferedImage img, int x0, int y0, int w, int h) {
        long r = 0, g = 0, b = 0;
        for (int y = y0; y < y0 + h; y++) {
            for (int x = x0; x < x0 + w; x++) {
                int p = img.getRGB(x, y);
                r += (p >> 16) & 255;
                g += (p >> 8) & 255;
                b += p & 255;
            }
        }
        int n = w * h;
        return 0xFF000000 | ((int) (r / n) << 16) | ((int) (g / n) << 8) | (int) (b / n);
    }

    private static int shade(int argb, float f) {
        int r = Math.min(255, (int) (((argb >> 16) & 255) * f));
        int g = Math.min(255, (int) (((argb >> 8) & 255) * f));
        int b = Math.min(255, (int) ((argb & 255) * f));
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static void fill(BufferedImage img, int x0, int y0, int w, int h, int argb) {
        for (int y = y0; y < y0 + h; y++) {
            for (int x = x0; x < x0 + w; x++) {
                img.setRGB(x, y, argb);
            }
        }
    }
}
