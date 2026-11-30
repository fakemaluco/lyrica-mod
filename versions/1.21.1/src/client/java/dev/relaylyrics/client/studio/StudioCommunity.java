package dev.relaylyrics.client.studio;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class StudioCommunity {
    public static final int PAGE_LIMIT = 24;
    public static final int MAX_SCRIPT_LENGTH = 16_384;

    private StudioCommunity() { }

    public record Card(UUID code, String name, String previewText, String typography, String layout, String output,
                       String author, UUID authorUuid, long applies, String enter, String idle, String beat, String exit,
                       String composition, String grouping, String position, StudioGroundPhysics.Settings physics) {
        public Card(UUID code, String name, String previewText, String typography, String layout, String output,
                    String author, UUID authorUuid, long applies, String enter, String idle, String beat, String exit,
                    String composition) {
            this(code,name,previewText,typography,layout,output,author,authorUuid,applies,enter,idle,beat,exit,
                    composition,"","",StudioGroundPhysics.Settings.EMPTY);
        }
        public String phrase() { return previewText.isBlank() ? "WE FEEL THE MUSIC" : previewText; }
        public String avatarUrl() { return authorUuid == null ? "" : "https://mc-heads.net/avatar/" + authorUuid + "/64"; }
    }

    /** Lightweight catalog preview; never installs or executes downloaded scripts. */
    public record PreviewWord(double alpha, double x, double y, double scale) { }
    public static int activeWordIndex(int count, double seconds) {
        if (count <= 0) return -1;
        double t = ((seconds % 5.4) + 5.4) % 5.4;
        if (t < .25 || t > 4.55) return -1;
        double progress = (t - .25) / 4.30;
        return Math.clamp((int) Math.floor(progress * count), 0, count - 1);
    }
    public static PreviewWord previewWord(Card card, int index, int count, double seconds, boolean animate) {
        if (!animate || count <= 0) return new PreviewWord(1, 0, 0, 1);
        double t = ((seconds % 5.4) + 5.4) % 5.4;
        double delay = count <= 1 ? 0 : Math.min(index * (.75 / Math.max(1, count - 1)), .85);
        double p = Math.clamp((t - delay) / .45, 0, 1);
        double eased = 1 - Math.pow(1 - p, 3);
        boolean hasEnter = !card.enter().isBlank() && !card.enter().equals("none");
        boolean hasExit = !card.exit().isBlank() && !card.exit().equals("none");
        double exit = hasExit ? Math.clamp((t - 4.55 - delay * .2) / .55, 0, 1) : 0;
        double idle = !card.idle().isBlank() && !card.idle().equals("none") ? Math.sin(t * 2.1 + index * .35) : 0;
        double pulse = !card.beat().isBlank() && !card.beat().equals("none") ? .045 * Math.pow(Math.max(0, Math.sin(t * Math.PI * 4)), 4) : 0;
        boolean side = card.enter().contains("side") || card.enter().contains("slide") || card.enter().contains("left") || card.enter().contains("right");
        double x = hasEnter && side ? (1 - eased) * -8 : 0;
        double y = idle * 1.2 + (hasEnter && !side ? (1 - eased) * 5 : 0);
        double scale = (hasEnter ? .86 + .14 * eased : 1) + pulse;
        double alpha = Math.clamp((hasEnter ? eased : 1) * (1 - exit), 0, 1);
        // Preview metadata only: use the same bounded landing envelope as the world renderer.
        // A small catalog card cannot represent real terrain or individual shaped glyphs.
        if (card.physics() != null && card.physics().active()
                && (card.position().startsWith("ground") || "adaptive_cinema2".equals(card.position()))) {
            var physics = card.physics();
            double phaseStart = switch (physics.effectiveUnit()) {
                case CHARACTER, WORD -> Math.min(index * .10, 1.2);
                case CHUNK -> Math.min((index / 3) * .20, 1.2);
                case PHRASE -> 0;
            };
            var sample = StudioGroundPhysics.sample(physics, Math.round(t * 1000),
                    Math.round(phaseStart * 1000), Math.round((phaseStart + 1.2) * 1000));
            y -= Math.min(6, sample.lift() * 1.5);
            scale *= sample.scaleY();
            if (t < phaseStart) alpha = 0;
        }
        return new PreviewWord(alpha, x, y, Math.clamp(scale * (1 - .13 * exit), .2, 1.8));
    }
    public record Page(List<Card> cards, Integer nextOffset) { }
    public record Preset(UUID code, String name, String script) { }

    public static final class RequestError extends RuntimeException {
        private final int status;

        public RequestError(int status) {
            super("Studio Community HTTP " + status);
            this.status = status;
        }

        public static int statusOf(Throwable error) {
            for (Throwable cause = error; cause != null; cause = cause.getCause()) {
                if (cause instanceof RequestError request) return request.status;
            }
            return 0;
        }
    }

    public static Page parsePage(JsonNode response, int offset) {
        var presets = response.path("presets");
        if (!presets.isArray() || presets.size() > PAGE_LIMIT) throw new RequestError(502);
        var cards = new ArrayList<Card>(presets.size());
        for (var node : presets) {
            UUID code = code(node.path("code").asText());
            String name = label(node.path("name").asText(), 120);
            if (code == null || name.isEmpty() || cards.stream().anyMatch(card -> card.code().equals(code))) continue;
            var preview = node.path("preview");
            cards.add(new Card(code, name, label(node.path("preview_text").asText(), 160),
                    preview.path("typography").asText(), preview.path("layout").asText(), preview.path("output").asText(),
                    label(node.path("author").asText(), 32), code(node.path("author_uuid").asText()),
                    Math.max(0L, node.path("applies").asLong(0L)), preview.path("enter").asText(),
                    preview.path("idle").asText(), preview.path("beat").asText(), preview.path("exit").asText(),
                    preview.path("composition").asText(), preview.path("grouping").asText(),
                    preview.path("position").asText(), previewPhysics(preview)));
        }
        var next = response.path("next");
        Integer nextOffset = next.isIntegralNumber() && next.canConvertToInt() && next.intValue() == offset + PAGE_LIMIT
                && next.intValue() <= 10_000 ? next.intValue() : null;
        return new Page(List.copyOf(cards), nextOffset);
    }

    private static StudioGroundPhysics.Settings previewPhysics(JsonNode preview) {
        var unit = StudioGroundPhysics.Unit.parse(preview.path("fallUnit").asText(""));
        return new StudioGroundPhysics.Settings(
                "true".equals(preview.path("groundPhysics").asText()), unit,
                number(preview,"fallHeight"), number(preview,"impactBounce"), number(preview,"impactSquash"),
                number(preview,"gravity"), number(preview,"fallDuration"),
                "true".equals(preview.path("impactShadow").asText()),
                !"false".equals(preview.path("groundTerrain").asText()),
                "true".equals(preview.path("impactParticles").asText()),
                "true".equals(preview.path("impactWave").asText())).sanitize();
    }
    private static Double number(JsonNode node,String key) {
        String text=node.path(key).asText("");
        if(text.length()>40) return null;
        try {
            double value=Double.parseDouble(text);
            return Double.isFinite(value) ? value : null;
        } catch(NumberFormatException ignored) { return null; }
    }

    public static Preset parsePreset(JsonNode response, UUID expected) {
        var node = response.path("preset");
        UUID code = code(node.path("code").asText());
        String name = label(node.path("name").asText(), 120);
        var script = node.path("script_text");
        if (!expected.equals(code) || name.isEmpty() || !script.isTextual() || script.textValue().isBlank()
                || script.textValue().length() > MAX_SCRIPT_LENGTH) throw new RequestError(422);
        return new Preset(code, name, script.textValue());
    }

    private static String label(String text, int maxLength) {
        String safe = text.replaceAll("[\\p{Cc}\\p{Cf}§]", " ").strip();
        return safe.substring(0, safe.offsetByCodePoints(0, Math.min(maxLength, safe.codePointCount(0, safe.length()))));
    }

    private static UUID code(String value) {
        try {
            UUID code = UUID.fromString(value);
            return code.toString().equalsIgnoreCase(value) ? code : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public record Grid(int columns, int rows, int cardWidth, int cardHeight) {
        public static Grid fit(int width, int height) {
            int columns = Math.clamp((width + 6) / 110, 1, 4);
            int rows = Math.clamp((height + 6) / 78, 1, 4);
            return new Grid(columns, rows, (width - 6 * (columns - 1)) / columns,
                    Math.max(36, Math.min(112, (height - 6 * (rows - 1)) / rows)));
        }

        public int pageSize() { return columns * rows; }
    }
}
