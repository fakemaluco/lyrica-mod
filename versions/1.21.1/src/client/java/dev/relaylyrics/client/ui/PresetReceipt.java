package dev.relaylyrics.client.ui;

import dev.relaylyrics.client.RelayLyricsClient;
import dev.relaylyrics.client.music.PlatformTextures;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/** A confirmation drawn in the HUD or just above an open inventory. */
public final class PresetReceipt {
    private static final PresetReceiptMotion MOTION = new PresetReceiptMotion();
    private static final int HEIGHT = 24;
    private static final Identifier CHECK = Identifier.of("relaylyrics", "textures/gui/lucide/check.png");

    private PresetReceipt() { }

    public static void show() {
        MOTION.show(System.nanoTime(), RelayLyricsClient.preferences().isLyricsAnimations());
    }

    public static void renderHud(DrawContext context) {
        var window = MinecraftClient.getInstance().getWindow();
        render(context, window.getScaledWidth() / 2, window.getScaledHeight() - 52);
    }

    public static void render(DrawContext context, int center, int bottom) {
        boolean animate = RelayLyricsClient.preferences().isLyricsAnimations();
        double visible = MOTION.visible(System.nanoTime(), animate);
        if (visible < .025) return;

        var client = MinecraftClient.getInstance();
        var font = client.textRenderer;
        var label = Text.translatable("music.lyrica.preset.receipt");
        int contentWidth = font.getWidth(label) + 16;
        int width = Math.max(114, contentWidth + 24);
        int viewport = client.getWindow().getScaledWidth();
        int x = Math.clamp(center - width / 2, 2, Math.max(2, viewport - width - 2));
        int y = Math.max(3, bottom - HEIGHT);
        int travel = Math.max(0, client.getWindow().getScaledHeight() - y + 2);
        int contentX = x + (width - contentWidth) / 2;
        float pivotX = x + width / 2f;
        float pivotY = y + HEIGHT / 2f;
        float scale = animate ? (float) SettingsMotion.modalScale(visible) : 1;
        int mint = SettingsMotion.opacity(0xFFC0F2D8, visible);

        GuiTransform.nextLayer(context);
        GuiTransform.push(context);
        try {
            GuiTransform.translate(context, pivotX, pivotY + (animate ? (float) (travel * (1 - visible)) : 0));
            GuiTransform.scale(context, scale, scale);
            GuiTransform.translate(context, -pivotX, -pivotY);
            RoundedGui.smoothFill(context, x, y, width, HEIGHT, HEIGHT / 2,
                    SettingsMotion.opacity(0xF0223B32, visible));
            RoundedGui.smoothOutline(context, x, y, width, HEIGHT, HEIGHT / 2,
                    SettingsMotion.opacity(0xFF487A65, visible));
            PlatformTextures.drawTinted(context, CHECK, contentX, y + 5,
                    14, 14, 0, 0, 192, 192, 192, 192, mint);
            context.drawText(font, label, contentX + 16, y + 8, mint, false);
        } finally {
            GuiTransform.pop(context);
        }
    }
}
