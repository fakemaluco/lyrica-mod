package dev.relaylyrics.client.studio.composition;

import dev.relaylyrics.client.studio.StudioContext;
import dev.relaylyrics.client.studio.StudioOverrides;
import dev.relaylyrics.client.studio.script.LyricaScriptInterpreter;
import dev.relaylyrics.client.studio.script.LyricaScriptSandbox;
import dev.relaylyrics.client.studio.script.ScriptAst;
import dev.relaylyrics.client.studio.world.StudioWorldSession;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic multi-pass procedural typography solver:
 * 1) Lookahead & Sizing Pass (scales, rotations, styles, spacing, priorities)
 * 2) Dependency Graph + Cycle Detection + Topological Positioning Pass
 * 3) Minimum-spacing Overlap Resolution & Phrase Centering
 */
public final class PhraseCompositionSolver {
    public enum Pass { SIZING, POSITIONING }

    public record CompositionResult(
            List<StudioOverrides.PieceOverride> overrides,
            int cyclesResolved,
            int overlapsResolved,
            List<WordLayoutState> finalStates,
            dev.relaylyrics.client.studio.sync.SyncHierarchy.LineNode syncLine,
            dev.relaylyrics.client.studio.sync.SyncDirectives syncDirectives) {
        public static final CompositionResult EMPTY = new CompositionResult(
                List.of(), 0, 0, List.of(), null, dev.relaylyrics.client.studio.sync.SyncDirectives.EMPTY);

        public CompositionResult(
                List<StudioOverrides.PieceOverride> overrides,
                int cyclesResolved,
                int overlapsResolved,
                List<WordLayoutState> finalStates) {
            this(overrides, cyclesResolved, overlapsResolved, finalStates, null,
                    dev.relaylyrics.client.studio.sync.SyncDirectives.EMPTY);
        }
    }

    private static final int MAX_OVERLAP_ITERATIONS = 12;

    private PhraseCompositionSolver() { }

    public static CompositionResult solve(
            ScriptAst.CompiledLyricaScript script,
            StudioContext.PhraseContext phrase) {
        if (script == null || script.statements().isEmpty() || phrase == null || phrase.words().isEmpty()) {
            return CompositionResult.EMPTY;
        }

        int count = phrase.words().size();
        List<WordLayoutState> states = new ArrayList<>(count);
        for (StudioContext.MeasuredWord word : phrase.words()) {
            states.add(new WordLayoutState(word));
        }
        StudioWorldSession worldSession = new StudioWorldSession(phrase.world());
        var syncLine = dev.relaylyrics.client.studio.sync.SyncHierarchy.fromPhrase(phrase);
        var syncDirectives = new dev.relaylyrics.client.studio.sync.SyncDirectives();

        // Pass 1: Lookahead & Sizing (two micro-passes so forward size lookahead like next.scale sees resolved scales)
        List<Set<Integer>> dependencies = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Set<Integer> deps = new LinkedHashSet<>();
            LyricaScriptInterpreter.executeWordInPhrase(script, phrase, states, i, Pass.SIZING, deps, worldSession, syncLine, syncDirectives);
            deps.remove(i);
            dependencies.add(deps);
        }
        boolean anySizeOrRotChange = false;
        for (WordLayoutState state : states) {
            if ((state.scaleExplicit && Math.abs(state.scale - WordLayoutState.DEFAULT_SCALE_UNITS) > 0.05)
                    || state.rotExplicit || state.priority != 0) {
                anySizeOrRotChange = true;
                break;
            }
        }
        if (anySizeOrRotChange) {
            for (int i = 0; i < count; i++) {
                Set<Integer> deps = dependencies.get(i);
                LyricaScriptInterpreter.executeWordInPhrase(script, phrase, states, i, Pass.SIZING, deps, worldSession);
                deps.remove(i);
            }
        }

        // Pass 2: Cycle Detection & Topological Ordering
        int cyclesResolved = breakCycles(dependencies, states);
        List<Integer> order = topologicalOrder(dependencies, states);

        for (int idx : order) {
            LyricaScriptInterpreter.executeWordInPhrase(script, phrase, states, idx, Pass.POSITIONING, null, worldSession, syncLine, syncDirectives);
        }

        StudioPhraseLayout.apply(states, worldSession.view());
        boolean anyProceduralPos = false;
        anySizeOrRotChange = false;
        for (WordLayoutState state : states) {
            if (state.positionExplicit) anyProceduralPos = true;
            if ((state.scaleExplicit && Math.abs(state.scale - WordLayoutState.DEFAULT_SCALE_UNITS) > 0.05) || state.rotExplicit) {
                anySizeOrRotChange = true;
            }
            if (state.priority > 0 || (state.scaleExplicit && state.scale > WordLayoutState.DEFAULT_SCALE_UNITS * 1.15)) {
                state.emphasis = true;
            }
        }

        // Pass 3: Overlap Resolution & Centering (plus automatic horizontal reflow when only scale/rotation changed)
        int overlapsResolved = 0;
        double centerShiftX = 0.0;
        double centerShiftY = 0.0;
        if (!anyProceduralPos && anySizeOrRotChange && count > 1) {
            reflowRowsByScale(states);
            anyProceduralPos = true;
        } else if (anyProceduralPos) {
            overlapsResolved = resolveOverlaps(states);
            double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
            double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
            for (WordLayoutState s : states) {
                WordBounds b = s.bounds();
                minX = Math.min(minX, b.minX());
                maxX = Math.max(maxX, b.maxX());
                minY = Math.min(minY, b.minY());
                maxY = Math.max(maxY, b.maxY());
            }
            if (Double.isFinite(minX) && Double.isFinite(maxX)) {
                centerShiftX = (minX + maxX) * 0.5;
                centerShiftY = (minY + maxY) * 0.5;
            }
        }

        anyProceduralPos |= StudioPhraseLayout.applyTransforms(states);
        List<StudioOverrides.PieceOverride> overrides = new ArrayList<>(count);
        for (WordLayoutState state : states) {
            overrides.add(state.toPieceOverride(centerShiftX, centerShiftY, anyProceduralPos));
        }
        return new CompositionResult(overrides, cyclesResolved, overlapsResolved, states, syncLine, syncDirectives);
    }

    private static void reflowRowsByScale(List<WordLayoutState> states) {
        Map<Long, List<WordLayoutState>> rows = new HashMap<>();
        for (WordLayoutState state : states) {
            long rowKey = Math.round(state.baseY * 100.0);
            rows.computeIfAbsent(rowKey, ignored -> new ArrayList<>()).add(state);
        }
        for (List<WordLayoutState> row : rows.values()) {
            if (row.size() <= 1) continue;
            row.sort(Comparator.comparingDouble(s -> s.baseX));
            double totalWidth = 0.0;
            double[] widths = new double[row.size()];
            double[] gaps = new double[row.size()];
            for (int i = 0; i < row.size(); i++) {
                widths[i] = row.get(i).bounds().width();
                totalWidth += widths[i];
                if (i > 0) {
                    gaps[i] = Math.max(row.get(i - 1).spacing, row.get(i).spacing);
                    totalWidth += gaps[i];
                }
            }
            double cursorX = -totalWidth * 0.5;
            for (int i = 0; i < row.size(); i++) {
                if (i > 0) cursorX += gaps[i];
                WordLayoutState s = row.get(i);
                s.x = cursorX + widths[i] * 0.5;
                s.y = s.baseY;
                cursorX += widths[i];
            }
        }
    }

    /** Breaks dependency cycles using 3-color DFS, dropping edges from higher-priority anchors first. */
    private static int breakCycles(List<Set<Integer>> deps, List<WordLayoutState> states) {
        int n = deps.size();
        int[] color = new int[n]; // 0=unvisited, 1=visiting, 2=done
        int cycles = 0;
        for (int i = 0; i < n; i++) {
            if (color[i] == 0) {
                cycles += dfsBreak(i, deps, states, color, new ArrayList<>());
            }
        }
        return cycles;
    }

    private static int dfsBreak(
            int u,
            List<Set<Integer>> deps,
            List<WordLayoutState> states,
            int[] color,
            List<Integer> stack) {
        color[u] = 1;
        stack.add(u);
        int cycles = 0;
        List<Integer> targets = new ArrayList<>(deps.get(u));
        for (int v : targets) {
            if (v < 0 || v >= deps.size()) {
                deps.get(u).remove(v);
                continue;
            }
            if (color[v] == 1) {
                // Cycle detected on edge u -> v. Keep higher-priority anchor stable by breaking its outgoing dep.
                int breakFrom = u;
                int breakTo = v;
                int posInStack = stack.indexOf(v);
                if (posInStack >= 0) {
                    int bestIdx = u;
                    int bestPrio = states.get(u).priority;
                    for (int k = posInStack; k < stack.size(); k++) {
                        int node = stack.get(k);
                        int p = states.get(node).priority;
                        if (p > bestPrio || (p == bestPrio && node < bestIdx)) {
                            bestIdx = node;
                            bestPrio = p;
                        }
                    }
                    int nextInCycle = (stack.indexOf(bestIdx) + 1 < stack.size())
                            ? stack.get(stack.indexOf(bestIdx) + 1) : v;
                    if (deps.get(bestIdx).contains(nextInCycle)) {
                        breakFrom = bestIdx;
                        breakTo = nextInCycle;
                    }
                }
                deps.get(breakFrom).remove(breakTo);
                cycles++;
            } else if (color[v] == 0) {
                cycles += dfsBreak(v, deps, states, color, stack);
            }
        }
        stack.removeLast();
        color[u] = 2;
        return cycles;
    }

    private static List<Integer> topologicalOrder(List<Set<Integer>> deps, List<WordLayoutState> states) {
        int n = deps.size();
        // Edge u -> v means u depends on v, so v must run before u.
        List<List<Integer>> dependents = new ArrayList<>(n);
        int[] inDegree = new int[n];
        for (int i = 0; i < n; i++) dependents.add(new ArrayList<>());
        for (int u = 0; u < n; u++) {
            for (int v : deps.get(u)) {
                if (v >= 0 && v < n && v != u) {
                    dependents.get(v).add(u);
                    inDegree[u]++;
                }
            }
        }
        Deque<Integer> ready = new ArrayDeque<>();
        List<Integer> roots = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (inDegree[i] == 0) roots.add(i);
        }
        roots.sort(Comparator.comparingInt((Integer i) -> states.get(i).priority).reversed().thenComparingInt(i -> i));
        ready.addAll(roots);

        List<Integer> order = new ArrayList<>(n);
        boolean[] added = new boolean[n];
        while (!ready.isEmpty()) {
            int cur = ready.pollFirst();
            if (added[cur]) continue;
            added[cur] = true;
            order.add(cur);
            for (int dep : dependents.get(cur)) {
                if (--inDegree[dep] == 0) {
                    ready.addLast(dep);
                }
            }
        }
        for (int i = 0; i < n; i++) {
            if (!added[i]) order.add(i);
        }
        return order;
    }

    private static int resolveOverlaps(List<WordLayoutState> states) {
        int n = states.size();
        int resolved = 0;
        for (int iter = 0; iter < MAX_OVERLAP_ITERATIONS; iter++) {
            boolean movedAny = false;
            for (int i = 0; i < n; i++) {
                WordLayoutState a = states.get(i);
                if (!a.avoidOverlap) continue;
                for (int j = i + 1; j < n; j++) {
                    WordLayoutState b = states.get(j);
                    if (!b.avoidOverlap || (a.managedLayout != null && a.managedLayout.equals(b.managedLayout))) continue;
                    if (Math.abs(a.z - b.z) >= 0.30) continue;
                    double minSpacing = Math.max(a.overlapGap != null ? a.overlapGap : a.spacing,
                            b.overlapGap != null ? b.overlapGap : b.spacing);
                    WordBounds ba = a.bounds();
                    WordBounds bb = b.bounds();
                    if (!ba.overlaps2D(bb, minSpacing)) continue;

                    double overlapX = ba.overlapDepthX(bb, minSpacing);
                    double overlapY = ba.overlapDepthY(bb, minSpacing);
                    if (overlapX <= 1e-4 || overlapY <= 1e-4) continue;

                    // Move lower-priority word (or higher index on tie)
                    WordLayoutState mover = (b.priority < a.priority || (b.priority == a.priority && j > i)) ? b : a;
                    WordLayoutState anchor = mover == b ? a : b;
                    WordBounds bm = mover == b ? bb : ba;
                    WordBounds baAnchor = mover == b ? ba : bb;

                    if (overlapY <= overlapX) {
                        double dir = bm.centerY() >= baAnchor.centerY() ? 1.0 : -1.0;
                        mover.y += dir * (overlapY + 0.02);
                    } else {
                        double dir = bm.centerX() >= baAnchor.centerX() ? 1.0 : -1.0;
                        mover.x += dir * (overlapX + 0.02);
                    }
                    mover.positionExplicit = true;
                    resolved++;
                    movedAny = true;
                }
            }
            if (!movedAny) break;
        }
        return resolved;
    }

    // ---- Composition Geometry Helpers (called from LyricaScriptInterpreter during POSITIONING) ----

    public static double[] computeRelative(
            WordLayoutState self,
            WordLayoutState target,
            String relation,
            String sideOrEdge,
            double gap) {
        WordBounds tb = target.bounds();
        WordBounds sb = self.bounds();
        double halfW = sb.width() * 0.5;
        double halfH = sb.height() * 0.5;
        double safeGap = Math.max(0.0, Double.isFinite(gap) ? gap : Math.max(self.spacing, target.spacing));

        String rel = relation.toLowerCase(Locale.ROOT);
        return switch (rel) {
            case "above" -> new double[]{ alignX(self.align, tb, halfW), tb.maxY() + halfH + safeGap, target.z };
            case "below" -> new double[]{ alignX(self.align, tb, halfW), tb.minY() - halfH - safeGap, target.z };
            case "beside" -> {
                String side = sideOrEdge == null ? "right" : sideOrEdge.strip().toLowerCase(Locale.ROOT);
                double nx = "left".equals(side) ? tb.minX() - halfW - safeGap : tb.maxX() + halfW + safeGap;
                yield new double[]{ nx, target.y, target.z };
            }
            case "behind" -> new double[]{ target.x, target.y, target.z - Math.max(0.35, safeGap) };
            case "in_front" -> new double[]{ target.x, target.y, target.z + Math.max(0.35, safeGap) };
            case "center" -> new double[]{ target.x, target.y, target.z };
            case "align_edges" -> {
                String edge = sideOrEdge == null ? "left" : sideOrEdge.strip().toLowerCase(Locale.ROOT);
                yield switch (edge) {
                    case "left" -> new double[]{ tb.minX() + halfW, self.y, self.z };
                    case "right" -> new double[]{ tb.maxX() - halfW, self.y, self.z };
                    case "top" -> new double[]{ self.x, tb.maxY() - halfH, self.z };
                    case "bottom" -> new double[]{ self.x, tb.minY() + halfH, self.z };
                    default -> new double[]{ tb.centerX(), self.y, self.z };
                };
            }
            default -> new double[]{ self.x, self.y, self.z };
        };
    }

    public static double[] computeStack(
            WordLayoutState self,
            WordLayoutState target,
            List<WordLayoutState> all,
            String direction,
            double gap) {
        String dir = direction == null ? "down" : direction.strip().toLowerCase(Locale.ROOT);
        double safeGap = Math.max(0.0, Double.isFinite(gap) ? gap : Math.max(self.spacing, target.spacing));
        WordBounds anchorBounds = target.bounds();
        WordBounds selfBounds = self.bounds();
        double halfW = selfBounds.width() * 0.5;
        double halfH = selfBounds.height() * 0.5;

        if ("up".equals(dir)) {
            double topY = anchorBounds.maxY();
            for (int i = 0; i < self.index; i++) {
                WordLayoutState prev = all.get(i);
                if (prev.positionExplicit && Math.abs(prev.x - target.x) < Math.max(anchorBounds.width(), prev.bounds().width()) * 0.75) {
                    topY = Math.max(topY, prev.bounds().maxY());
                }
            }
            return new double[]{ alignX(self.align, anchorBounds, halfW), topY + halfH + safeGap, target.z };
        }
        double bottomY = anchorBounds.minY();
        for (int i = 0; i < self.index; i++) {
            WordLayoutState prev = all.get(i);
            if (prev.positionExplicit && Math.abs(prev.x - target.x) < Math.max(anchorBounds.width(), prev.bounds().width()) * 0.75) {
                bottomY = Math.min(bottomY, prev.bounds().minY());
            }
        }
        return new double[]{ alignX(self.align, anchorBounds, halfW), bottomY - halfH - safeGap, target.z };
    }

    public static double[] computeSmallBlock(
            WordLayoutState self,
            WordLayoutState target,
            List<WordLayoutState> all,
            double maxWidth,
            double gap) {
        double safeGap = Math.max(0.08, Double.isFinite(gap) ? gap : self.spacing);
        double limit = Math.max(1.5, Double.isFinite(maxWidth) ? maxWidth : 4.5);
        WordBounds tb = target.bounds();
        WordBounds sb = self.bounds();
        double startX = tb.maxX() + safeGap;
        double curX = startX;
        double curY = tb.maxY() - sb.height() * 0.5;
        double rowHeight = sb.height();

        for (int i = target.index + 1; i < self.index; i++) {
            WordLayoutState mid = all.get(i);
            WordBounds mb = mid.bounds();
            if (curX - startX + mb.width() > limit && curX > startX) {
                curX = startX;
                curY -= rowHeight + safeGap;
                rowHeight = mb.height();
            }
            curX += mb.width() + safeGap;
            rowHeight = Math.max(rowHeight, mb.height());
        }
        if (curX - startX + sb.width() > limit && curX > startX) {
            curX = startX;
            curY -= rowHeight + safeGap;
        }
        return new double[]{ curX + sb.width() * 0.5, curY, target.z };
    }

    public static double[] computeAround(
            WordLayoutState self,
            WordLayoutState target,
            List<WordLayoutState> all,
            String preferredSlot,
            double gap) {
        double safeGap = Math.max(0.08, Double.isFinite(gap) ? gap : Math.max(self.spacing, target.spacing));
        WordBounds tb = target.bounds();
        WordBounds sb = self.bounds();
        double hw = sb.width() * 0.5;
        double hh = sb.height() * 0.5;

        Map<String, double[]> slots = new HashMap<>();
        slots.put("above", new double[]{ tb.centerX(), tb.maxY() + hh + safeGap, target.z });
        slots.put("below", new double[]{ tb.centerX(), tb.minY() - hh - safeGap, target.z });
        slots.put("right", new double[]{ tb.maxX() + hw + safeGap, tb.centerY(), target.z });
        slots.put("left", new double[]{ tb.minX() - hw - safeGap, tb.centerY(), target.z });
        slots.put("top_right", new double[]{ tb.maxX() + hw + safeGap, tb.maxY() + hh * 0.6, target.z });
        slots.put("top_left", new double[]{ tb.minX() - hw - safeGap, tb.maxY() + hh * 0.6, target.z });
        slots.put("bottom_right", new double[]{ tb.maxX() + hw + safeGap, tb.minY() - hh * 0.6, target.z });
        slots.put("bottom_left", new double[]{ tb.minX() - hw - safeGap, tb.minY() - hh * 0.6, target.z });

        if (preferredSlot != null && !preferredSlot.isBlank()) {
            double[] exact = slots.get(preferredSlot.strip().toLowerCase(Locale.ROOT));
            if (exact != null) return exact;
        }

        String[] order = { "above", "below", "right", "left", "top_right", "top_left", "bottom_right", "bottom_left" };
        for (String key : order) {
            double[] cand = slots.get(key);
            if (isSlotFree(self, cand[0], cand[1], cand[2], all, safeGap)) {
                return cand;
            }
        }
        return slots.get(order[self.index % order.length]);
    }

    public static double[] computeFillSpace(
            WordLayoutState self,
            WordLayoutState target,
            List<WordLayoutState> all,
            double gap) {
        double safeGap = Math.max(0.08, Double.isFinite(gap) ? gap : self.spacing);
        double originX = target != null ? target.x : 0.0;
        double originY = target != null ? target.y : 0.0;
        double originZ = target != null ? target.z : 0.0;
        WordBounds sb = self.bounds();
        double stepX = Math.max(0.8, sb.width() * 0.65 + safeGap);
        double stepY = Math.max(0.6, sb.height() + safeGap);

        for (int ring = 0; ring <= 4; ring++) {
            for (int dy = -ring; dy <= ring; dy++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    if (Math.abs(dx) != ring && Math.abs(dy) != ring) continue;
                    double cx = originX + dx * stepX;
                    double cy = originY + dy * stepY;
                    if (isSlotFree(self, cx, cy, originZ, all, safeGap)) {
                        return new double[]{ cx, cy, originZ };
                    }
                }
            }
        }
        return new double[]{ originX, originY - (self.index + 1) * stepY, originZ };
    }

    public static double[] computeRandomValidPosition(
            WordLayoutState self,
            WordLayoutState target,
            List<WordLayoutState> all,
            List<String> candidates,
            double gap,
            LyricaScriptSandbox.DeterministicRng rng) {
        double safeGap = Math.max(0.08, Double.isFinite(gap) ? gap : Math.max(self.spacing, target.spacing));
        List<String> pool = (candidates == null || candidates.isEmpty())
                ? List.of("above", "below", "left", "right")
                : candidates;

        List<double[]> valid = new ArrayList<>();
        List<double[]> fallback = new ArrayList<>();
        for (String candName : pool) {
            String norm = candName.strip().toLowerCase(Locale.ROOT);
            double[] pos = switch (norm) {
                case "above", "below", "behind", "in_front" -> computeRelative(self, target, norm, null, safeGap);
                case "left", "right" -> computeRelative(self, target, "beside", norm, safeGap);
                default -> computeAround(self, target, all, norm, safeGap);
            };
            fallback.add(pos);
            if (isSlotFree(self, pos[0], pos[1], pos[2], all, safeGap)) {
                valid.add(pos);
            }
        }
        List<double[]> chosenFrom = valid.isEmpty() ? fallback : valid;
        if (chosenFrom.isEmpty()) return new double[]{ self.x, self.y, self.z };
        return chosenFrom.get(rng.nextInt(chosenFrom.size()));
    }

    private static boolean isSlotFree(
            WordLayoutState self,
            double cx,
            double cy,
            double cz,
            List<WordLayoutState> all,
            double minSpacing) {
        WordBounds cand = WordBounds.compute(
                cx, cy, cz,
                self.baseWidth, self.baseHeight,
                self.scaleMultiplier(),
                self.rotX, self.rotY, self.rotZ,
                self.anchor);
        for (WordLayoutState other : all) {
            if (other == self || !other.positionExplicit) continue;
            if (cand.overlaps2D(other.bounds(), Math.max(minSpacing, other.spacing))) {
                return false;
            }
        }
        return true;
    }

    private static double alignX(String align, WordBounds targetBounds, double selfHalfW) {
        String a = align == null ? "center" : align.strip().toLowerCase(Locale.ROOT);
        return switch (a) {
            case "left" -> targetBounds.minX() + selfHalfW;
            case "right" -> targetBounds.maxX() - selfHalfW;
            default -> targetBounds.centerX();
        };
    }
}
