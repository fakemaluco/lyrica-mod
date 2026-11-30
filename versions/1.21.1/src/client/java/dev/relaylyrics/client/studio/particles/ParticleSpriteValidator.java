package dev.relaylyrics.client.studio.particles;

import dev.relaylyrics.client.studio.graphics.StudioAssetRegistry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Strict binary PNG validator for custom particle sprites.
 * Checks magic bytes, byte-size cap, and IHDR dimensions before any pixel allocation
 * to prevent PNG zip bombs, path traversal, or OOM crashes.
 */
public final class ParticleSpriteValidator {
    public static final int MAX_BYTES = 64 * 1024;
    public static final int MAX_DIMENSION = 128;
    public static final int MAX_SPRITES_PER_PRESET = 8;

    private static final byte[] PNG_MAGIC = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    public record ValidationResult(boolean valid, int width, int height, String reason, Path resolvedPath) { }

    private ParticleSpriteValidator() { }

    public static ValidationResult validateBytes(byte[] bytes) {
        if (bytes == null || bytes.length < 24) {
            return new ValidationResult(false, 0, 0, "PNG inválido ou truncado", null);
        }
        if (bytes.length > MAX_BYTES) {
            return new ValidationResult(false, 0, 0, "Sprite excede " + (MAX_BYTES / 1024) + " KB", null);
        }
        for (int i = 0; i < PNG_MAGIC.length; i++) {
            if (bytes[i] != PNG_MAGIC[i]) {
                return new ValidationResult(false, 0, 0, "Assinatura PNG inválida", null);
            }
        }
        if (bytes[12] != 'I' || bytes[13] != 'H' || bytes[14] != 'D' || bytes[15] != 'R') {
            return new ValidationResult(false, 0, 0, "Cabeçalho IHDR ausente", null);
        }
        int width = readIntBE(bytes, 16);
        int height = readIntBE(bytes, 20);
        if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION) {
            return new ValidationResult(false, width, height,
                    "Dimensão inválida (" + width + "x" + height + ", máx " + MAX_DIMENSION + "x" + MAX_DIMENSION + ")",
                    null);
        }
        return new ValidationResult(true, width, height, "ok", null);
    }

    public static ValidationResult validateAsset(StudioAssetRegistry registry, String assetId) {
        if (registry == null) return new ValidationResult(false, 0, 0, "Registry ausente", null);
        var resolved = registry.resolve(assetId);
        if (!resolved.valid() || !"png".equals(resolved.format())) {
            return new ValidationResult(false, 0, 0,
                    resolved.valid() ? "Apenas PNG é suportado para partículas" : resolved.reason(), null);
        }
        try {
            if (!Files.isRegularFile(resolved.resolvedPath())) {
                return new ValidationResult(false, 0, 0, "Sprite não encontrado", resolved.resolvedPath());
            }
            long size = Files.size(resolved.resolvedPath());
            if (size > MAX_BYTES) {
                return new ValidationResult(false, 0, 0, "Sprite excede " + (MAX_BYTES / 1024) + " KB", resolved.resolvedPath());
            }
            byte[] bytes = Files.readAllBytes(resolved.resolvedPath());
            ValidationResult res = validateBytes(bytes);
            return new ValidationResult(res.valid(), res.width(), res.height(), res.reason(), resolved.resolvedPath());
        } catch (IOException io) {
            return new ValidationResult(false, 0, 0, "Erro ao ler sprite: " + io.getMessage(), resolved.resolvedPath());
        }
    }

    private static int readIntBE(byte[] b, int off) {
        return ((b[off] & 0xFF) << 24)
                | ((b[off + 1] & 0xFF) << 16)
                | ((b[off + 2] & 0xFF) << 8)
                | (b[off + 3] & 0xFF);
    }
}
