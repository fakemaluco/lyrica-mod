package dev.relaylyrics.client.studio;

/** One submission per main world frame; shadow callbacks never consume the main frame. */
public final class StudioRenderPassGate {
    private boolean open, claimed;
    public void begin(boolean shadow) {
        if (shadow) return;
        open=true; claimed=false;
    }
    public boolean claim(boolean shadow) {
        if (shadow || !open || claimed) return false;
        claimed=true; return true;
    }
    public boolean finish(boolean shadow) {
        if (shadow || !open) return false;
        open=false; return true;
    }
}
