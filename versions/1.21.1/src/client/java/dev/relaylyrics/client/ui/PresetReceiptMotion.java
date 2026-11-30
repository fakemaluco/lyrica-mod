package dev.relaylyrics.client.ui;

/** Repeated receipts extend the hold and reverse an in-progress exit from its current pose. */
final class PresetReceiptMotion {
    private static final long HOLD = 3_500_000_000L;
    private static final int TRAVEL_MS = 300;
    private static final long LEAVE = TRAVEL_MS * 1_000_000L;
    private final SettingsMotion.Tween appearance = new SettingsMotion.Tween(0);
    private long deadline;
    private boolean active;

    void show(long now, boolean animate) {
        if (!active || now - deadline >= LEAVE) appearance.snap(0);
        else if (now - deadline >= 0) visible(now, animate);
        deadline = now + HOLD;
        active = true;
        appearance.to(1, TRAVEL_MS, SettingsMotion.Curve.OUT, now, animate);
    }

    double visible(long now, boolean animate) {
        if (!active) return 0;
        if (now - deadline >= (animate ? LEAVE : 0)) {
            active = false;
            appearance.snap(0);
            return 0;
        }
        if (now - deadline >= 0) {
            appearance.to(0, TRAVEL_MS, SettingsMotion.Curve.OUT, deadline, animate);
        } else if (!animate) {
            appearance.snap(1);
        }
        return appearance.value(now);
    }
}
