package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsSpatial.Bounds;
import dev.relaylyrics.client.music.WorldLyricsSpatial.Vector;
import java.util.*;

/** Optional client-only diagnostics. Never initiates a world query. */
public final class StudioPlacementDebug {
    public enum Reason {
        SUPPORT(0xFF55E69A), NO_SUPPORT(0xFFFF576B), RELIEF(0xFFFFB24D),
        OUTSIDE_VIEW(0xFFB19AFF), OVERLAP(0xFFFFD66D), OBSTRUCTED(0xFFFF576B),
        ACCEPTED(0xFF53DFB0), ACTIVE(0xFF73D5FF), SWEEP_CLEAR(0xFF60E0C5),
        SWEEP_BLOCKED(0xFFFF8267), BUDGET(0xFFFFD66D);
        public final int color;
        Reason(int color) { this.color=color; }
    }
    public record Segment(Vector from,Vector to,Reason reason) { }
    public record Region(Bounds bounds,Reason reason) { }
    public static final int MAX_SEGMENTS=128, MAX_REGIONS=32;
    private static final long TTL=1_250_000_000L;
    private final LinkedHashMap<Segment,Long> segments=new LinkedHashMap<>();
    private final LinkedHashMap<Region,Long> regions=new LinkedHashMap<>();
    private final LinkedHashSet<Region> active=new LinkedHashSet<>();
    private final EnumMap<Reason,Integer> counts=new EnumMap<>(Reason.class);
    private boolean enabled;
    private long now;
    private static volatile String summary="";
    public boolean enabled() { return enabled; }
    public static String summary() { return summary; }
    public void begin(boolean enabled,long now) {
        this.enabled=enabled; this.now=now;
        if(!enabled) { clear(); return; }
        segments.values().removeIf(t->now<t || now-t>TTL);
        regions.values().removeIf(t->now<t || now-t>TTL);
        active.clear();
    }
    public void segment(Vector from,Vector to,Reason reason) {
        if(!enabled || !from.finite() || !to.finite()) return;
        Segment mark=new Segment(from,to,reason);
        if(!segments.containsKey(mark)) count(reason);
        store(segments,mark,MAX_SEGMENTS);
    }
    public void region(Bounds bounds,Reason reason) {
        if(!enabled || !bounds.finite()) return;
        Region mark=new Region(bounds,reason);
        if(!regions.containsKey(mark)) count(reason);
        store(regions,mark,MAX_REGIONS);
    }
    public void active(Bounds bounds) {
        if(enabled && bounds.finite() && active.size()<16) active.add(new Region(bounds,Reason.ACTIVE));
    }
    public void count(Reason reason) {
        if(enabled) counts.merge(reason,1,(a,b)->a>=1_000_000?a:a+b);
    }
    private <T> void store(LinkedHashMap<T,Long> map,T key,int limit) {
        map.remove(key); map.put(key,now);
        while(map.size()>limit) map.remove(map.keySet().iterator().next());
    }
    public List<Segment> segments() { return List.copyOf(segments.keySet()); }
    public List<Region> regions() {
        var result=new ArrayList<>(regions.keySet()); result.addAll(active); return List.copyOf(result);
    }
    public void publish(String tier,double frameMs,double cpuMs,int rays,int sweeps,boolean sky) {
        if(!enabled) return;
        summary=String.format(Locale.ROOT,"%s | %.1f ms / CPU %.2f ms | rays %d | sweeps %d | %s | support %d / reject %d",
                tier,frameMs,cpuMs,rays,sweeps,sky?"SKY":"GROUND",counts.getOrDefault(Reason.SUPPORT,0),
                counts.getOrDefault(Reason.NO_SUPPORT,0)+counts.getOrDefault(Reason.RELIEF,0)+
                counts.getOrDefault(Reason.OBSTRUCTED,0)+counts.getOrDefault(Reason.OVERLAP,0)+counts.getOrDefault(Reason.OUTSIDE_VIEW,0));
    }
    public void clear() { segments.clear(); regions.clear(); active.clear(); counts.clear(); summary=""; }
}
