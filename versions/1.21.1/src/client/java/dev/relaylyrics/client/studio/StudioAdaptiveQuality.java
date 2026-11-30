package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.music.WorldLyricsDirector;

/** Render-thread policy: only optional visual work is controlled here. */
public final class StudioAdaptiveQuality {
    public enum Mode { AUTO, QUALITY, PERFORMANCE, MANUAL }
    public enum Tier {
        LOW(0, 0, 0, false, 0, 0, false, false),
        MEDIUM(2, 10, 6, true, 120, 120, false, true),
        HIGH(6, 16, 14, true, 320, 260, true, true),
        ULTRA(8, 20, 24, true, 600, 480, true, true);
        private final int particles, waveSegments, impacts;
        private final boolean shadows;
        private final int maxActiveParticles, maxSpawnsPerSecond;
        private final boolean allowCustomSprites, allowWorldPostPass;
        Tier(int particles, int waveSegments, int impacts, boolean shadows,
             int maxActiveParticles, int maxSpawnsPerSecond, boolean allowCustomSprites, boolean allowWorldPostPass) {
            this.particles = particles; this.waveSegments = waveSegments; this.impacts = impacts; this.shadows = shadows;
            this.maxActiveParticles = maxActiveParticles; this.maxSpawnsPerSecond = maxSpawnsPerSecond;
            this.allowCustomSprites = allowCustomSprites; this.allowWorldPostPass = allowWorldPostPass;
        }
        public int particles() { return particles; }
        public int waveSegments() { return waveSegments; }
        public int impacts() { return impacts; }
        public boolean shadows() { return shadows; }
        public int maxActiveParticles() { return maxActiveParticles; }
        public int maxSpawnsPerSecond() { return maxSpawnsPerSecond; }
        public boolean allowCustomSprites() { return allowCustomSprites; }
        public boolean allowWorldPostPass() { return allowWorldPostPass; }
        public WorldLyricsDirector.Quality cap(WorldLyricsDirector.Quality requested) {
            if (this == LOW || this == MEDIUM) return WorldLyricsDirector.Quality.LOW;
            if (this == HIGH && requested == WorldLyricsDirector.Quality.HIGH) return WorldLyricsDirector.Quality.MEDIUM;
            return requested;
        }
    }
    private Tier tier=Tier.ULTRA;
    private Mode mode;
    private long last, badSince=-1, goodSince=-1, switchedAt;
    private double frameMs=16.7, cpuMs;
    public Tier update(Mode selected,WorldLyricsDirector.Quality manual,long now) {
        if (mode!=selected) { reset(); mode=selected; switchedAt=now; }
        if (last!=0) {
            double dt=(now-last)/1_000_000.0;
            if (dt<=0 || dt>500) { badSince=goodSince=-1; frameMs=16.7; cpuMs=0; }
            else frameMs += (Math.max(.5,dt)-frameMs)*.12;
        }
        last=now;
        if(selected==Mode.QUALITY) return tier=Tier.ULTRA;
        if(selected==Mode.PERFORMANCE) return tier=Tier.MEDIUM;
        if(selected==Mode.MANUAL) return tier=switch(manual) {
            case LOW -> Tier.LOW; case MEDIUM -> Tier.HIGH; case HIGH -> Tier.ULTRA;
        };
        // Do not punish stable 30/60 FPS caps simply for not reaching high refresh rates.
        // CPU time is submission time, not a GPU timer.
        boolean pressured=cpuMs>3.5 || frameMs>42 && cpuMs>1.25;
        boolean stable=cpuMs<1.6 && frameMs<38;
        if(pressured) {
            if(badSince<0) badSince=now;
            goodSince=-1;
            if(now-badSince>=500_000_000L && now-switchedAt>=800_000_000L && tier.ordinal()>0) {
                tier=Tier.values()[tier.ordinal()-1]; switchedAt=now; badSince=now;
            }
        } else if(stable) {
            if(goodSince<0) goodSince=now;
            badSince=-1;
            if(now-goodSince>=5_000_000_000L && now-switchedAt>=5_000_000_000L && tier!=Tier.ULTRA) {
                tier=Tier.values()[tier.ordinal()+1]; switchedAt=now; goodSince=now;
            }
        } else { badSince=goodSince=-1; }
        return tier;
    }
    public void recordCpu(long elapsedNanos) {
        if(elapsedNanos<0) return;
        double ms=Math.min(100,elapsedNanos/1_000_000.0);
        cpuMs+=(ms-cpuMs)*.15;
    }
    public Tier effects(double distance,boolean shaderActive) {
        if(mode==Mode.MANUAL || mode==Mode.QUALITY) return tier;
        int level=tier.ordinal();
        if(distance>36) level--;
        if(distance>72) level--;
        if(shaderActive && frameMs>30 && cpuMs>1.6) level--;
        return Tier.values()[Math.max(0,level)];
    }
    public double frameMs() { return frameMs; }
    public double cpuMs() { return cpuMs; }
    public Tier tier() { return tier; }
    public void reset() { tier=Tier.ULTRA; mode=null; last=0; badSince=goodSince=-1; switchedAt=0; frameMs=16.7; cpuMs=0; }
}
