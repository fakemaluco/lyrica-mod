package dev.fandroid.client.music;

import dev.fandroid.client.music.PopupDockLayout.Rect;

/** Placement, pointer corridor and independent springs for the island meters. */
public final class IslandMeterMotion {
    public enum Module { STEREO, WAVEFORM, SCOPE }

    public record Placement(boolean stereo, boolean stereoLeft, boolean wave, boolean waveLeft,
                            boolean waveOuter, int waveWidth, boolean scope, boolean scopeLeft, int scopeWidth) {
        public Placement(boolean stereo, boolean stereoLeft, boolean wave, boolean waveLeft,
                         boolean waveOuter, int waveWidth) {
            this(stereo, stereoLeft, wave, waveLeft, waveOuter, waveWidth, false, false, 116);
        }
    }
    public record Grip(Rect bounds, double progress, double maxWidth) {}
    public record Bubble(Rect anchor, Rect bounds, Rect close, boolean left, double emergence, double neck) {}
    public record Frame(Bubble stereo, Bubble wave, Bubble scope, Grip waveGrip, Grip scopeGrip,
                        Rect add, Rect pickWave, Rect pickStereo, Rect pickScope, double menuProgress,
                        boolean menuInteractive, boolean menuLeft) {
        public boolean hitsControl(double x, double y) {
            return contains(add, x, y) || menuInteractive && (contains(pickWave, x, y) || contains(pickStereo, x, y)
                    || contains(pickScope, x, y)) || hitsClose(stereo, x, y) || hitsClose(wave, x, y) || hitsClose(scope, x, y);
        }

        private static boolean hitsClose(Bubble bubble, double x, double y) {
            return bubble != null && contains(bubble.close(), x, y);
        }
    }

    private final SpringValue stereo = new SpringValue(0, 3, .58);
    private final SpringValue waveform = new SpringValue(0, 3, .58);
    private final SpringValue scope = new SpringValue(0, 3, .58);
    private final SpringValue picker = new SpringValue(0, 3.2, .55);
    private final SpringValue gripMotion = new SpringValue(0, 4, .72);
    private final SpringValue scopeGripMotion = new SpringValue(0, 4, .72);
    private final SpringValue scopeWidthMotion = new SpringValue(0, 6, .82);
    private final SpringValue widthMotion = new SpringValue(0, 6, .82);
    private Frame frame = new Frame(null, null, null, null, null, null, null, null, null, 0, false, false);
    private Rect corridor;
    private boolean armed, menuOpen, menuLeft;

    public boolean keepsIslandExpanded(double x, double y) {
        return armed && contains(corridor, x, y) || near(frame.stereo(), x, y) || near(frame.wave(), x, y) || near(frame.scope(), x, y);
    }

    private static boolean near(Bubble bubble, double x, double y) {
        return bubble != null && bubble.emergence() > .6 && bubble.bounds().near(x, y, 6);
    }

    public Frame frame() { return frame; }
    public void toggleMenu() { menuOpen = !menuOpen; menuLeft = frame.menuLeft(); }
    public void closeMenu() { menuOpen = false; }
    public static boolean contains(Rect box, double x, double y) { return box != null && box.contains(x, y); }

    public Frame update(Rect island, int viewport, double scale, double x, double y, boolean interactive,
                        Module resizing, Placement saved, double delta, boolean animated) {
        double reach = Math.max(4, 8 * scale);
        double gap = Math.max(4, 10 * scale);
        boolean over = interactive && island.near(x, y, reach);
        boolean overModule = interactive && (near(frame.stereo(), x, y) || near(frame.wave(), x, y) || near(frame.scope(), x, y));
        armed = interactive && (over || resizing != null || keepsIslandExpanded(x, y));
        if (!armed) menuOpen = false;
        boolean allMounted = saved.stereo() && saved.wave() && saved.scope();
        if (allMounted) menuOpen = false;
        double tMenu = progress(picker, menuOpen, delta, animated);
        boolean side = menuOpen || tMenu > .015 ? menuLeft : over || overModule ? x < island.centerX() : frame.menuLeft();
        double tStereo = progress(stereo, saved.stereo(), delta, animated);
        double tWave = progress(waveform, saved.wave(), delta, animated);
        double tScope = progress(scope, saved.scope(), delta, animated);
        double height = Math.max(island.height(), PopupDockLayout.EXPANDED_HEIGHT * scale * .57);
        double buttonSize = Math.max(11, 26 * scale);
        double margin = Math.max(4, allMounted ? reach : buttonSize + gap);
        double waveSpace = sideSpace(island, viewport, saved.waveLeft(), gap, margin);
        if (saved.waveLeft() == saved.stereoLeft() && tStereo > .005)
            waveSpace -= (height + gap) * Math.min(1, tStereo);
        if (saved.waveLeft() == saved.scopeLeft() && tScope > .005) {
            double reserve = Math.min(Math.max(0, waveSpace - Math.min(waveSpace * .45, 96 * scale)),
                    Math.max(height * .75, saved.scopeWidth() * scale) + gap);
            waveSpace -= reserve * Math.min(1, tScope);
        }
        double shownWidth = panelWidth(widthMotion, saved.waveWidth(), waveSpace, height, scale, delta, animated);

        boolean sharedSide = saved.waveLeft() == saved.stereoLeft();
        Bubble stereoBubble, waveBubble;
        if (sharedSide && !saved.waveOuter()) {
            waveBubble = bubble(island, viewport, saved.waveLeft(), shownWidth, height, gap, tWave, armed && saved.wave(), animated);
            stereoBubble = bubble(anchor(island, waveBubble, tWave), viewport, saved.stereoLeft(), height, height, gap,
                    tStereo, armed && saved.stereo(), animated);
        } else {
            stereoBubble = bubble(island, viewport, saved.stereoLeft(), height, height, gap, tStereo, armed && saved.stereo(), animated);
            Rect anchor = sharedSide ? anchor(island, stereoBubble, tStereo) : island;
            waveBubble = bubble(anchor, viewport, saved.waveLeft(), shownWidth, height, gap, tWave, armed && saved.wave(), animated);
        }

        Rect scopeAnchor = island;
        if (saved.scopeLeft() == saved.stereoLeft()) scopeAnchor = anchor(scopeAnchor, stereoBubble, tStereo);
        if (saved.scopeLeft() == saved.waveLeft()) scopeAnchor = anchor(scopeAnchor, waveBubble, tWave);
        double scopeSpace = sideSpace(scopeAnchor, viewport, saved.scopeLeft(), gap, margin);
        double scopeWidth = panelWidth(scopeWidthMotion, saved.scopeWidth(), scopeSpace, height, scale, delta, animated);
        Bubble scopeBubble = bubble(scopeAnchor, viewport, saved.scopeLeft(), scopeWidth, height, gap, tScope,
                armed && saved.scope(), animated);

        Grip waveGrip = grip(waveBubble, saved.wave(), resizing == Module.WAVEFORM, gripMotion,
                waveSpace, scale, x, y, reach, delta, animated);
        Grip scopeGrip = grip(scopeBubble, saved.scope(), resizing == Module.SCOPE, scopeGripMotion,
                scopeSpace, scale, x, y, reach, delta, animated);

        Rect add = null, pickWave = null, pickStereo = null, pickScope = null;
        Rect region = union(union(union(island, bounds(stereoBubble)), bounds(waveBubble)), bounds(scopeBubble));
        if ((armed && !allMounted) || tMenu > .005) {
            double edge = side ? region.x() : region.right();
            double xButton = Math.clamp(side ? edge - gap - buttonSize : edge + gap, 1, Math.max(1, viewport - buttonSize - 1));
            double at = island.centerY() - buttonSize / 2;
            if (tMenu > .005) {
                double base = at + buttonSize * .34 * tMenu;
                pickStereo = new Rect(xButton, base, buttonSize, buttonSize);
                pickWave = pickerChild(xButton, base, buttonSize, tMenu, -1);
                pickScope = pickerChild(xButton, base, buttonSize, tMenu, 1);
                region = union(union(union(region, pickWave), pickStereo), pickScope);
            }
            if (armed && !allMounted && !menuOpen) {
                add = new Rect(xButton, at, buttonSize, buttonSize);
                region = union(region, add);
            }
        }
        corridor = armed ? new Rect(region.x() - reach, region.y() - reach, region.width() + reach * 2, region.height() + reach * 2) : null;
        frame = new Frame(stereoBubble, waveBubble, scopeBubble, waveGrip, scopeGrip, add, pickWave, pickStereo, pickScope,
                tMenu, menuOpen && tMenu > .58, side);
        return frame;
    }

    private static double sideSpace(Rect anchor, int viewport, boolean left, double gap, double margin) {
        return (left ? anchor.x() : viewport - anchor.right()) - gap - margin;
    }

    private static double panelWidth(SpringValue spring, int savedWidth, double available, double height,
                                     double scale, double delta, boolean animated) {
        double max = Math.max(12, available);
        double target = Math.min(max, Math.max(height * .75, savedWidth * scale));
        if (!animated || spring.position() == 0) spring.snap(target);
        else {
            spring.setGoal(target);
            spring.step(delta);
        }
        return Math.min(max, spring.position());
    }

    private Grip grip(Bubble bubble, boolean shown, boolean dragging, SpringValue animation, double available,
                      double scale, double x, double y, double reach, double delta, boolean animated) {
        Rect bounds = null;
        boolean active = false;
        if (bubble != null && shown && bubble.emergence() > .75 && armed) {
            Rect body = bubble.bounds();
            double edge = bubble.left() ? body.x() : body.right();
            double reachX = Math.max(4, 7 * scale);
            bounds = new Rect(edge - reachX, body.y() + body.height() * .27, reachX * 2, body.height() * .46);
            active = dragging || bounds.near(x, y, reach);
        }
        double amount = progress(animation, active, delta, animated);
        return bounds != null && (active || amount >= .015)
                ? new Grip(bounds, amount, Math.max(0, available / Math.max(.05, scale))) : null;
    }

    private static Rect pickerChild(double x, double base, double size, double progress, int direction) {
        double w = size * (.52 + .48 * progress);
        double pull = (size + 3) * progress + size * .48 * progress * (1 - progress);
        double y = base + size / 2 + direction * pull - w / 2;
        return new Rect(x + (size - w) / 2, Math.max(1, y), w, w);
    }

    private static double progress(SpringValue spring, boolean open, double delta, boolean animated) {
        if (animated) {
            spring.setGoal(open ? 1 : 0);
            spring.step(delta);
        } else spring.snap(open ? 1 : 0);
        return Math.clamp(spring.position(), 0, 1.10);
    }

    private static Rect anchor(Rect island, Bubble bubble, double emergence) {
        // While the inner module opens, let its neighbour follow the moving outer edge.
        return bubble != null && emergence > .35 ? union(island, bubble.bounds()) : island;
    }

    private static Bubble bubble(Rect anchor, int viewport, boolean left, double width, double height, double gap,
                                 double progress, boolean controls, boolean animated) {
        if (progress <= .005) return null;
        double w = width * (.38 + .62 * progress), h = height * (.38 + .62 * progress);
        double overlap = w * .74 * Math.pow(Math.max(0, 1 - progress), 3);
        double distance = gap * progress - overlap;
        double edge = left ? anchor.x() : anchor.right();
        double x = Math.clamp(left ? edge - distance - w : edge + distance, 0, Math.max(0, viewport - w));
        Rect body = new Rect(x, anchor.y(), w, h);
        Rect close = null;
        if (controls && progress > .72) {
            double size = Math.clamp(h * .23, 7, 18);
            double inset = Math.max(2, h * .08);
            close = new Rect(left ? x + inset : body.right() - size - inset, body.y() + inset, size, size);
        }
        double neck = animated ? 1 - LyricsAnimation.smoother((progress - .44) / .50) : 0;
        return new Bubble(anchor, body, close, left, progress, neck);
    }

    private static Rect bounds(Bubble bubble) { return bubble == null ? null : bubble.bounds(); }

    private static Rect union(Rect a, Rect b) {
        if (b == null) return a;
        double left = Math.min(a.x(), b.x()), top = Math.min(a.y(), b.y());
        return new Rect(left, top, Math.max(a.right(), b.right()) - left, Math.max(a.bottom(), b.bottom()) - top);
    }
}
