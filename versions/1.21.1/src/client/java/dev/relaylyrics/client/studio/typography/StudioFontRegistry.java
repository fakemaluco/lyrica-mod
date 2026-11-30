package dev.relaylyrics.client.studio.typography;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * Controlled local font registry supporting custom TTF/OTF fonts inside a sandboxed directory.
 */
public final class StudioFontRegistry {
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".ttf", ".otf");
    private final Path fontsRoot;

    public StudioFontRegistry(Path fontsRoot) {
        this.fontsRoot = fontsRoot == null ? Path.of("config", "lyrica", "fonts").toAbsolutePath().normalize()
                : fontsRoot.toAbsolutePath().normalize();
    }

    public record FontDescriptor(String id, Path path, String format, boolean variableFontSupported, boolean valid, String reason) { }

    public FontDescriptor resolve(String fontId) {
        if (fontId == null || fontId.isBlank()) {
            return new FontDescriptor("default", null, "builtin", false, true, "ok");
        }
        String clean = fontId.strip().replace('\\', '/');
        if (clean.contains("..") || clean.startsWith("/") || clean.contains(":")) {
            return new FontDescriptor(clean, null, "", false, false, "Caminho inválido fora da sandbox de fontes");
        }
        String lower = clean.toLowerCase(Locale.ROOT);
        if ("default".equals(lower) || "minecraft".equals(lower) || "sans".equals(lower) || "serif".equals(lower) || "mono".equals(lower)) {
            return new FontDescriptor(lower, null, "builtin", true, true, "ok");
        }
        String ext = "";
        for (String allowed : ALLOWED_EXTENSIONS) {
            if (lower.endsWith(allowed)) {
                ext = allowed.substring(1);
                break;
            }
        }
        if (ext.isEmpty()) {
            return new FontDescriptor(clean, null, "", false, false, "Formato de fonte não suportado (use .ttf ou .otf)");
        }
        Path candidate = fontsRoot.resolve(clean).normalize();
        if (!candidate.startsWith(fontsRoot)) {
            return new FontDescriptor(clean, null, ext, false, false, "Acesso negado fora de " + fontsRoot.getFileName());
        }
        boolean exists = Files.isRegularFile(candidate);
        return new FontDescriptor(clean, candidate, ext, "ttf".equals(ext) || "otf".equals(ext), true,
                exists ? "ok" : "registered (file pending)");
    }
}
