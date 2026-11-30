package dev.relaylyrics.client.music;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Minecraft 1.21.11 render-pipeline and GPU texture adapter. */
public final class PlatformTextures {
    private static double renderScale = 1;
    public static double renderScale() { return renderScale; }
    public static double beginUiScale(double value) { double old = renderScale; renderScale *= value; return old; }
    public static void endUiScale(double previous) { renderScale = previous; }

    private PlatformTextures() { }

    public static final class MeterTexture implements AutoCloseable {
        private static int nextId;
        private final String name = "island_meter_" + nextId++;
        private final int width, height;
        private final DynamicTexture texture;
        private final Identifier id;

        public MeterTexture(int width, int height) {
            this.width = width;
            this.height = height;
            texture = empty(name, width, height);
            id = register(name, texture);
        }

        public void update(int[] pixels) {
            NativeImage image = texture.getPixels();
            for (int y = 0, i = 0; y < height; y++) for (int x = 0; x < width; x++)
                setColorArgb(image, x, y, pixels[i++]);
            upload(texture);
        }

        public void draw(GuiGraphicsExtractor context, int x, int y, int w, int h, double opacity) {
            PlatformTextures.draw(context, id, x, y, w, h, 0, 0, width, height, width, height, opacity, 1);
        }

        @Override
        public void close() { retireEffectMask(id); }
    }

    static DynamicTexture fromImage(String name, NativeImage image) {
        return new SmoothDynamicTexture(() -> name, image);
    }

    public static DynamicTexture empty(String name, int width, int height) {
        return new SmoothDynamicTexture(name, width, height);
    }

    /** Physical pixels represented by one logical GUI pixel. */
    public static double guiScale() {
        return Math.max(.05, Minecraft.getInstance().getWindow().getGuiScale() * renderScale);
    }

    public static boolean supportsRoundedCoverComposite() { return true; }

    public static Identifier register(String name, DynamicTexture texture) {
        Identifier id = Identifier.fromNamespaceAndPath("relaylyrics", "dynamic/" + name.replaceAll("[^a-z0-9_/.-]", "_"));
        Minecraft.getInstance().getTextureManager().register(id, texture);
        return id;
    }

    static void flush(GuiGraphicsExtractor context) {
        // DrawContext owns render-state submission on 1.21.11; drawing through the GUI
        // pipeline below is already ordered and there is no public manual flush method.
    }

    public static Identifier registerEffectMask(String name, LyricsEffectRaster.Mask mask) {
        return registerEffectMask(name, mask, true);
    }

    public static Identifier registerSharpEffectMask(String name, LyricsEffectRaster.Mask mask) {
        return registerEffectMask(name, mask, false);
    }

    private static Identifier registerEffectMask(String name, LyricsEffectRaster.Mask mask, boolean smooth) {
        DynamicTexture texture = new SmoothDynamicTexture(name, mask.width(), mask.height(),
                smooth ? FilterMode.LINEAR : FilterMode.NEAREST);
        NativeImage image = texture.getPixels();
        for (int y = 0; y < mask.height(); y++) for (int x = 0; x < mask.width(); x++)
            setColorArgb(image, x, y, (mask.alpha()[y * mask.width() + x] & 255) << 24 | 0xFFFFFF);
        texture.upload();
        return register(name, texture);
    }

    public static void upload(DynamicTexture texture) {
        texture.upload();
    }

    public static void retireEffectMask(Identifier id) {
        RenderSystem.queueFencedTask(() -> Minecraft.getInstance().getTextureManager().release(id));
    }

    public static Identifier registerUiMask(String name, int width, int height, byte[] alpha) {
        if (width <= 0 || height <= 0 || width > 4096 || height > 1024 || (long) width * height != alpha.length)
            throw new IllegalArgumentException("Invalid UI text raster");
        DynamicTexture texture = empty(name, width, height);
        NativeImage image = texture.getPixels();
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++)
            setColorArgb(image, x, y, (alpha[y * width + x] & 255) << 24 | 0xFFFFFF);
        upload(texture);
        return register(name, texture);
    }

    public static void releaseEffectMask(Identifier id) {
        Minecraft.getInstance().getTextureManager().release(id);
    }

    public static void draw(GuiGraphicsExtractor context, Identifier id, int x, int y, int width, int height,
                            int cropX, int cropY, int cropWidth, int cropHeight,
                            int sourceWidth, int sourceHeight, double opacity, double brightness) {
        int light = Math.clamp((int) Math.round(brightness * 255), 0, 255);
        int alpha = Math.clamp((int) Math.round(opacity * 255), 0, 255);
        int color = alpha << 24 | light << 16 | light << 8 | light;
        context.blit(RenderPipelines.GUI_TEXTURED, id, x, y, cropX, cropY,
                width, height, cropWidth, cropHeight, sourceWidth, sourceHeight, color);
    }

    public static void drawTinted(GuiGraphicsExtractor context, Identifier id, int x, int y, int width, int height,
                                  int cropX, int cropY, int cropWidth, int cropHeight,
                                  int sourceWidth, int sourceHeight, int color) {
        context.blit(RenderPipelines.GUI_TEXTURED, id, x, y, cropX, cropY,
                width, height, cropWidth, cropHeight, sourceWidth, sourceHeight, color);
    }

    static int colorArgb(NativeImage image, int x, int y) {
        return image.getPixel(x, y);
    }

    public static void setUiPixel(NativeImage image, int x, int y, int argb) { setColorArgb(image, x, y, argb); }

    static void setColorArgb(NativeImage image, int x, int y, int argb) {
        image.setPixel(x, y, argb);
    }

    /**
     * 1.21.11 defaults every NativeImageBackedTexture to a repeating nearest sampler.
     * That is suitable for pixel atlases but tears the small rounded album composite
     * when the inventory's Modern layout scales it. Covers and generated GUI surfaces
     * need the same linear, edge-clamped sampling used by the 1.21.1 adapter.
     */
    private static final class SmoothDynamicTexture extends DynamicTexture {
        private SmoothDynamicTexture(Supplier<String> name, NativeImage image) {
            super(name, image);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        }

        private SmoothDynamicTexture(String name, int width, int height) {
            this(name, width, height, FilterMode.LINEAR);
        }

        private SmoothDynamicTexture(String name, int width, int height, FilterMode filter) {
            super(name, width, height, false);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(filter);
        }
    }
}
