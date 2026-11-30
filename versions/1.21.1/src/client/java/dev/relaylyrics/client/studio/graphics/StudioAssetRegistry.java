package dev.relaylyrics.client.studio.graphics;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * Controlled local asset resolver for Lyrica Studio textures (PNG/SVG).
 * Strictly sandboxed to a dedicated assets root; rejects path traversal and unsupported formats.
 */
public final class StudioAssetRegistry {
    public static final int MAX_TEXTURE_DIMENSION = 1024;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".png", ".svg");

    private final Path rootDir;

    public StudioAssetRegistry(Path rootDir) {
        this.rootDir = rootDir == null ? Path.of("config", "lyrica", "assets").toAbsolutePath().normalize()
                : rootDir.toAbsolutePath().normalize();
    }

    public record ResolvedAsset(String id, Path resolvedPath, String format, boolean valid, String reason) { }

    public ResolvedAsset resolve(String assetId) {
        if (assetId == null || assetId.isBlank()) {
            return new ResolvedAsset("", null, "", false, "ID de textura vazio");
        }
        String clean = assetId.strip().replace('\\', '/');
        if (clean.contains("..") || clean.startsWith("/") || clean.contains(":")) {
            return new ResolvedAsset(clean, null, "", false, "Caminho inválido fora da sandbox de assets");
        }
        String lower = clean.toLowerCase(Locale.ROOT);
        String ext = "";
        for (String allowed : ALLOWED_EXTENSIONS) {
            if (lower.endsWith(allowed)) {
                ext = allowed.substring(1);
                break;
            }
        }
        if (ext.isEmpty()) {
            return new ResolvedAsset(clean, null, "", false, "Formato não suportado (use .png ou .svg)");
        }
        Path candidate = rootDir.resolve(clean).normalize();
        if (!candidate.startsWith(rootDir)) {
            return new ResolvedAsset(clean, null, ext, false, "Acesso negado fora de " + rootDir.getFileName());
        }
        return new ResolvedAsset(clean, candidate, ext, true, "ok");
    }
}
