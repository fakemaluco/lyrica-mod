package dev.relaylyrics.client.studio.composition;

import dev.relaylyrics.client.studio.world.StudioWorldView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;

/** Layout in measured line-height units, applied after the word styling pass. */
public final class StudioPhraseLayout {
    private StudioPhraseLayout() { }

    public record ComposeOptions(
            String style,
            double density,
            int heroWords,
            double negativeSpace,
            boolean preserveOrder,
            double balance,
            boolean allowRotation) {
        public static final ComposeOptions DEFAULT = new ComposeOptions(
                "kinetic", 0.85, 1, 0.25, true, 0.8, false);

        public ComposeOptions {
            style = style == null || style.isBlank() ? "kinetic" : style.strip().toLowerCase(java.util.Locale.ROOT);
            density = Double.isFinite(density) ? Math.clamp(density, 0.2, 1.5) : 0.85;
            heroWords = Math.clamp(heroWords, 0, 8);
            negativeSpace = Double.isFinite(negativeSpace) ? Math.clamp(negativeSpace, 0.0, 0.9) : 0.25;
            balance = Double.isFinite(balance) ? Math.clamp(balance, 0.0, 1.0) : 0.8;
        }
    }

    public record Plan(String mode, List<Integer> indices, double width, double height,
                       double gap, int columns, int rows, String alignment, ComposeOptions compose) {
        public Plan(String mode, List<Integer> indices, double width, double height,
                    double gap, int columns, int rows, String alignment) {
            this(mode, indices, width, height, gap, columns, rows, alignment, null);
        }
    }

    public record Transform(List<Integer> indices, double x, double y, double z, double scale) { }

    public static void apply(List<WordLayoutState> states, StudioWorldView world) {
        var plans = new LinkedHashSet<Plan>();
        for (var word : states) {
            if (word.phraseLayout != null) plans.add(word.phraseLayout);
        }
        for (var plan : plans) {
            var words = plan.indices().stream().map(states::get).toList();
            if (words.isEmpty()) continue;
            switch (plan.mode()) {
                case "grid" -> grid(words, plan);
                case "justify" -> justify(words, plan);
                case "compose" -> compose(words, plan, world);
                default -> pack(words, plan);
            }
            for (var word : words) word.managedLayout = plan;
        }
    }

    public static boolean applyTransforms(List<WordLayoutState> states) {
        var transforms = new LinkedHashSet<Transform>();
        for (var word : states) if (word.groupTransform != null) transforms.add(word.groupTransform);
        for (var transform : transforms) {
            var words = transform.indices().stream().map(states::get).toList();
            if (words.isEmpty()) continue;
            var b = bounds(words);
            for (var word : words) {
                word.resize(transform.scale());
                word.trySetPosition(b.centerX() + (word.x - b.centerX()) * transform.scale() + transform.x(),
                        b.centerY() + (word.y - b.centerY()) * transform.scale() + transform.y(),
                        word.z + transform.z(), Integer.MAX_VALUE);
            }
        }
        return !transforms.isEmpty();
    }

    private static void pack(List<WordLayoutState> words, Plan plan) {
        var rows = plan.rows() > 0 ? balancedRows(words, plan) : wrapRows(words, plan);
        double y = 0;
        for (var r : rows) {
            double width = r.stream().mapToDouble(word -> word.bounds().width()).sum();
            double room = Math.max(.05, plan.width() - plan.gap() * (r.size() - 1));
            double factor = Math.min(plan.mode().equals("auto_layout") ? 2.4 : 1, room / Math.max(.05, width));
            for (var word : r) word.resize(factor);
            double h = r.stream().mapToDouble(word -> word.bounds().height()).max().orElse(1);
            double total = r.stream().mapToDouble(word -> word.bounds().width()).sum()
                    + plan.gap() * (r.size() - 1);
            double x = switch (plan.alignment()) {
                case "left" -> -plan.width() / 2;
                case "right" -> plan.width() / 2 - total;
                default -> -total / 2;
            };
            for (var word : r) {
                var b = word.bounds();
                place(word, x + b.width() / 2, y - h + b.height() / 2);
                x += b.width() + plan.gap();
            }
            y -= h + plan.gap();
        }
        if (plan.mode().equals("auto_layout")) {
            var b = bounds(words);
            double factor = Math.min(1, Math.min(plan.width() / Math.max(.01, b.width()),
                    plan.height() / Math.max(.01, b.height())));
            if (factor < 1) {
                for (var word : words) {
                    var prior = word.bounds();
                    word.resize(factor);
                    place(word, (prior.centerX() - b.centerX()) * factor, (prior.centerY() - b.centerY()) * factor);
                }
            }
        }
    }

    private static List<List<WordLayoutState>> wrapRows(List<WordLayoutState> words, Plan plan) {
        List<List<WordLayoutState>> rows = new ArrayList<>();
        List<WordLayoutState> current = new ArrayList<>();
        double used = 0;
        for (var word : words) {
            double w = word.bounds().width();
            if (!current.isEmpty() && used + w + plan.gap() > plan.width()) {
                rows.add(current);
                current = new ArrayList<>();
                used = 0;
            }
            used += w + (current.isEmpty() ? 0 : plan.gap());
            current.add(word);
        }
        if (!current.isEmpty()) rows.add(current);
        return rows;
    }

    /** Pick boundaries in reading order, favoring rows with comparable widths. */
    private static List<List<WordLayoutState>> balancedRows(List<WordLayoutState> words, Plan plan) {
        int n = words.size(), count = Math.min(plan.rows(), n);
        double[] prefix = new double[n + 1];
        for (int i = 0; i < n; i++) prefix[i + 1] = prefix[i] + words.get(i).bounds().width();
        double ideal = Math.min(plan.width(), (prefix[n] + (n - count) * plan.gap()) / count);
        double[][] costs = new double[count + 1][n + 1];
        int[][] cuts = new int[count + 1][n + 1];
        for (var row : costs) java.util.Arrays.fill(row, Double.POSITIVE_INFINITY);
        costs[0][0] = 0;
        for (int r = 1; r <= count; r++) {
            for (int end = r; end <= n; end++) {
                for (int start = r - 1; start < end; start++) {
                    double width = prefix[end] - prefix[start] + (end - start - 1) * plan.gap();
                    double delta = width - ideal;
                    double overflow = Math.max(0, width - plan.width());
                    double cost = costs[r - 1][start] + delta * delta + 6 * overflow * overflow;
                    if (cost < costs[r][end]) {
                        costs[r][end] = cost;
                        cuts[r][end] = start;
                    }
                }
            }
        }
        List<List<WordLayoutState>> rows = new ArrayList<>(count);
        for (int r = count, end = n; r > 0; r--) {
            int start = cuts[r][end];
            rows.add(words.subList(start, end));
            end = start;
        }
        return rows.reversed();
    }

    private static void justify(List<WordLayoutState> words, Plan plan) {
        double width = words.stream().mapToDouble(w -> w.bounds().width()).sum();
        double room = Math.max(.05, plan.width() - plan.gap() * (words.size() - 1));
        if (width > room) for (var word : words) word.resize(room / width);
        width = words.stream().mapToDouble(w -> w.bounds().width()).sum();
        double gap = words.size() < 2 ? 0 : Math.max(plan.gap(), (plan.width() - width) / (words.size() - 1));
        double x = -(width + gap * (words.size() - 1)) / 2;
        for (var word : words) {
            var b = word.bounds();
            place(word, x + b.width() / 2, b.height() / 2);
            x += b.width() + gap;
        }
    }

    private static void grid(List<WordLayoutState> words, Plan plan) {
        int columns = Math.min(plan.columns(), words.size());
        double cellW = Math.max(.15, (plan.width() - plan.gap() * (columns - 1)) / columns);
        double y = 0;
        for (int start = 0; start < words.size(); start += columns) {
            var row = words.subList(start, Math.min(start + columns, words.size()));
            for (var word : row) word.resize(Math.min(1, cellW / Math.max(.01, word.bounds().width())));
            double h = row.stream().mapToDouble(w -> w.bounds().height()).max().orElse(1);
            for (int col = 0; col < row.size(); col++) {
                var word = row.get(col);
                place(word, (col - (columns - 1) * .5) * (cellW + plan.gap()), y - h / 2);
            }
            y -= h + plan.gap();
        }
    }

    private static void place(WordLayoutState word, double centerX, double centerY) {
        var b = word.bounds();
        word.trySetPosition(word.x + centerX - b.centerX(), word.y + centerY - b.centerY(), word.z,
                Integer.MAX_VALUE);
    }

    private record WordSlot(WordLayoutState word, double x, double y, double scaleFactor,
                            double rotZ, double width, double height, double inkOffset) { }

    private record ComposeWord(WordLayoutState word, double desiredScale, double rotZ,
                               double widthAtOne, double heightAtOne, double inkCenterAtOne) {
        double scale(double factor) { return WordLayoutState.clampScale(desiredScale * factor); }
        double width(double factor) { return Math.max(.1, widthAtOne * scale(factor)); }
        double height(double factor) { return Math.max(.1, heightAtOne * scale(factor)); }
    }

    private static void compose(List<WordLayoutState> words, Plan plan, StudioWorldView world) {
        ComposeOptions opts = plan.compose() != null ? plan.compose() : ComposeOptions.DEFAULT;
        int n = words.size();
        // Identify hero words (longest/highest-priority words)
        List<Integer> byImportance = new ArrayList<>();
        for (int i = 0; i < n; i++) byImportance.add(i);
        byImportance.sort((a, b) -> {
            int prioCmp = Integer.compare(words.get(b).priority, words.get(a).priority);
            if (prioCmp != 0) return prioCmp;
            return Double.compare(words.get(b).bounds().width(), words.get(a).bounds().width());
        });
        var heroSet = new java.util.HashSet<Integer>();
        for (int i = 0; i < Math.min(opts.heroWords(), n); i++) {
            heroSet.add(byImportance.get(i));
        }
        double heroBoost = switch (opts.style()) {
            case "poster" -> 1.48;
            case "editorial" -> 1.30;
            case "compact" -> 1.12;
            default -> 1.38; // kinetic
        };
        double[] initialScales = new double[n];
        for (int i = 0; i < n; i++) {
            initialScales[i] = heroSet.contains(i) ? (n == 1 ? 1.25 : heroBoost) : (opts.heroWords() > 0 ? 0.92 : 1.0);
        }

        List<WordLayoutState> ordered = new ArrayList<>(words);
        if (!opts.preserveOrder()) {
            ordered.sort((a, b) -> Double.compare(b.bounds().width(), a.bounds().width()));
        }

        var ink = new HashMap<WordLayoutState, StudioWorldView.VerticalInk>();
        if ("compact".equals(opts.style())) {
            for (var word : words) {
                if (word.rotX == 0 && word.rotY == 0 && word.rotZ == 0
                        && word.skewX == null && word.skewY == null && "center".equals(word.anchor)) {
                    var footprint = world.verticalInk(word.text, word.toPieceOverride(0, 0, false));
                    if (footprint != null) ink.put(word, footprint);
                }
            }
        }
        List<List<WordSlot>> candidates = new ArrayList<>();
        int firstRowCount = plan.rows() > 0 ? Math.min(n, plan.rows()) : 1;
        int lastRowCount = plan.rows() > 0 ? firstRowCount : Math.min(4, n);
        for (int rows = firstRowCount; rows <= lastRowCount; rows++) {
            candidates.add(buildComposeCandidate(words, ordered, initialScales, plan, opts, rows, false, false, ink));
            if ("center".equals(plan.alignment()) && ("kinetic".equals(opts.style()) || "editorial".equals(opts.style()))) {
                candidates.add(buildComposeCandidate(words, ordered, initialScales, plan, opts, rows, true, false, ink));
            }
            if (opts.allowRotation() && n >= 3) {
                candidates.add(buildComposeCandidate(words, ordered, initialScales, plan, opts, rows, false, true, ink));
            }
        }

        List<WordSlot> best = candidates.get(0);
        double bestScore = Double.NEGATIVE_INFINITY;
        for (var cand : candidates) {
            double score = scoreCandidate(cand, plan, opts);
            if (score > bestScore) {
                bestScore = score;
                best = cand;
            }
        }

        for (var slot : best) {
            slot.word().resize(slot.scaleFactor());
            if (Math.abs(slot.rotZ() - slot.word().rotZ) > 0.01) {
                slot.word().rotZ = slot.rotZ();
                slot.word().rotExplicit = true;
            }
            place(slot.word(), slot.x(), slot.y() - slot.inkOffset());
        }
    }

    private static List<WordSlot> buildComposeCandidate(
            List<WordLayoutState> originalOrder,
            List<WordLayoutState> ordered,
            double[] initialScales,
            Plan plan,
            ComposeOptions opts,
            int rowCount,
            boolean staggerRows,
            boolean rotateAccent,
            java.util.Map<WordLayoutState, StudioWorldView.VerticalInk> ink) {
        int n = ordered.size();
        int count = ordered.size();
        double gap = plan.gap() * (1.0 + opts.negativeSpace() * .6) / Math.max(.4, opts.density());
        var entries = new ArrayList<ComposeWord>(count);
        for (int i = 0; i < count; i++) {
            WordLayoutState word = ordered.get(i);
            double angle = rotateAccent && i == count - 1 && !word.rotExplicit
                    && word.bounds().width() < plan.height() * .65 ? -90 : word.rotZ;
            var unit = word.boundsAt(1, angle);
            var footprint = angle == 0 ? ink.get(word) : null;
            double scaleY = word.scaleY == null ? 1 : word.scaleY;
            double inkHeight = footprint == null ? unit.height() : footprint.height() * scaleY;
            double inkCenter = footprint == null ? 0 : footprint.centerY() * scaleY;
            entries.add(new ComposeWord(word, word.scaleMultiplier() * initialScales[originalOrder.indexOf(word)],
                    angle, unit.width(), inkHeight, inkCenter));
        }

        var rows = new ArrayList<List<ComposeWord>>(rowCount);
        for (int i = 0; i < rowCount; i++) {
            int start = (i * count + rowCount - 1) / rowCount;
            int end = ((i + 1) * count + rowCount - 1) / rowCount;
            rows.add(entries.subList(start, end));
        }

        // Reserve the spacing and fit the actual clamped sizes, even for deliberate size extremes.
        double fit = 1;
        if (!composeFits(rows, plan, gap, fit, staggerRows)) {
            double low = 0, high = 1;
            for (int i = 0; i < 24; i++) {
                double middle = (low + high) * .5;
                if (composeFits(rows, plan, gap, middle, staggerRows)) low = middle;
                else high = middle;
            }
            fit = low;
        }

        var slots = new ArrayList<WordSlot>(count);
        double y = 0;
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            double rowW = composeRowWidth(row, gap, fit);
            double rowH = composeRowHeight(row, fit);
            double stagger = staggerRows ? composeStagger(plan, rowW) : 0;
            double x = switch (plan.alignment()) {
                case "left" -> -plan.width() / 2;
                case "right" -> plan.width() / 2 - rowW;
                default -> -rowW / 2 + (i % 2 == 0 ? -stagger : stagger);
            };
            for (var entry : row) {
                double width = entry.width(fit), height = entry.height(fit);
                double centerY = "compact".equals(opts.style()) ? y - rowH + height / 2 : y - rowH / 2;
                slots.add(new WordSlot(entry.word(), x + width / 2, centerY,
                        entry.scale(fit) / entry.word().scaleMultiplier(), entry.rotZ(), width, height,
                        entry.inkCenterAtOne() * entry.scale(fit)));
                x += width + gap;
            }
            y -= rowH + gap;
        }
        double shiftY = (-y - gap) / 2;
        return slots.stream().map(s -> new WordSlot(s.word(), s.x(), s.y() + shiftY,
                s.scaleFactor(), s.rotZ(), s.width(), s.height(), s.inkOffset())).toList();
    }

    private static boolean composeFits(List<List<ComposeWord>> rows, Plan plan, double gap,
                                       double fit, boolean staggerRows) {
        double height = gap * (rows.size() - 1);
        for (var row : rows) {
            double width = composeRowWidth(row, gap, fit);
            if (width + (staggerRows ? 2 * composeStagger(plan, width) : 0) > plan.width()) return false;
            height += composeRowHeight(row, fit);
        }
        return height <= plan.height();
    }

    private static double composeRowWidth(List<ComposeWord> row, double gap, double fit) {
        double width = gap * (row.size() - 1);
        for (var word : row) width += word.width(fit);
        return width;
    }

    private static double composeRowHeight(List<ComposeWord> row, double fit) {
        double height = 0;
        for (var word : row) height = Math.max(height, word.height(fit));
        return height;
    }

    private static double composeStagger(Plan plan, double rowWidth) {
        return .18 * Math.min(plan.width() * .25, rowWidth * .18);
    }

    private static double scoreCandidate(List<WordSlot> slots, Plan plan, ComposeOptions opts) {
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        double sumArea = 0.0;
        double weightedX = 0.0;
        double weightedY = 0.0;
        for (var s : slots) {
            double w = s.width();
            double h = s.height();
            minX = Math.min(minX, s.x() - w / 2.0);
            maxX = Math.max(maxX, s.x() + w / 2.0);
            minY = Math.min(minY, s.y() - h / 2.0);
            maxY = Math.max(maxY, s.y() + h / 2.0);
            double area = w * h;
            sumArea += area;
            weightedX += s.x() * area;
            weightedY += s.y() * area;
        }
        double boxW = Math.max(0.05, maxX - minX);
        double boxH = Math.max(0.05, maxY - minY);
        double boxArea = boxW * boxH;
        double fillRatio = Math.clamp(sumArea / boxArea, 0.0, 1.0);
        double targetFill = Math.clamp(opts.density() * (1.0 - opts.negativeSpace() * 0.5), 0.15, 0.95);
        double fillScore = 1.0 - Math.abs(fillRatio - targetFill);

        double comX = sumArea > 0 ? Math.abs(weightedX / sumArea) / Math.max(0.5, boxW) : 0.0;
        double comY = sumArea > 0 ? Math.abs(weightedY / sumArea) / Math.max(0.5, boxH) : 0.0;
        double balanceScore = Math.max(0.0, 1.0 - (comX + comY)) * opts.balance();

        double aspect = boxW / boxH;
        double idealAspect = plan.width() / Math.max(0.5, plan.height());
        double aspectScore = 1.0 - Math.min(1.0, Math.abs(aspect - idealAspect) / Math.max(1.0, idealAspect));

        double overflow = Math.max(0, boxW / plan.width() - 1) + Math.max(0, boxH / plan.height() - 1);
        double usefulScale = slots.stream().mapToDouble(WordSlot::scaleFactor).average().orElse(1);
        return fillScore * 2.0 + balanceScore * 1.6 + aspectScore * 1.2
                + Math.min(1, usefulScale) - 12 * overflow;
    }

    private static WordBounds bounds(List<WordLayoutState> words) {
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        for (var word : words) {
            var b = word.bounds();
            minX = Math.min(minX, b.minX());
            maxX = Math.max(maxX, b.maxX());
            minY = Math.min(minY, b.minY());
            maxY = Math.max(maxY, b.maxY());
        }
        return new WordBounds(minX, maxX, minY, maxY, 0, 0);
    }
}
