package dev.fandroid.protocol.music;

/** Five normalized loopback meter values, timestamped locally when received. Stereo includes a short, bounded display snapshot. */
public record MusicAudioLevels(double bass, double lowMid, double mid, double highMid, double treble,
                               long sampledNanos, Stereo stereo, Waveform waveform) {
    /** Packed little-endian min/max pairs for L/R/Mid/Side, followed by three band energies. */
    public record Waveform(int rate, byte[] bins) {
        public static final int BIN_BYTES = 19;
        public Waveform { bins = bins.clone(); }
        @Override public byte[] bins() { return bins.clone(); }
    }
    public record Point(double left, double right) { }
    public record Stereo(java.util.List<Point> points, double leftPeak, double rightPeak, double correlation,
                         java.util.List<java.util.List<Point>> bands) {
        public Stereo(java.util.List<Point> points, double leftPeak, double rightPeak, double correlation) {
            this(points, leftPeak, rightPeak, correlation, java.util.List.of());
        }
        public Stereo {
            points = java.util.List.copyOf(points);
            bands = bands.stream().map(java.util.List::copyOf).toList();
        }
    }
    public MusicAudioLevels(double bass, double lowMid, double mid, double highMid, double treble, long sampledNanos) {
        this(bass, lowMid, mid, highMid, treble, sampledNanos, null, null);
    }
    public MusicAudioLevels withStereo(Stereo value) {
        return new MusicAudioLevels(bass, lowMid, mid, highMid, treble, sampledNanos, value, waveform);
    }
    public MusicAudioLevels withWaveform(Waveform value) {
        return new MusicAudioLevels(bass, lowMid, mid, highMid, treble, sampledNanos, stereo, value);
    }
    public static final MusicAudioLevels SILENT = new MusicAudioLevels(0,0,0,0,0,0);
    public static MusicAudioLevels fromMeter(int bass,int lowMid,int mid,int highMid,int treble,long now) {
        return new MusicAudioLevels(normalize(bass),normalize(lowMid),normalize(mid),normalize(highMid),normalize(treble),now);
    }
    private static double normalize(int value) { return Math.clamp(value,0,10_000)/10_000.0; }
    public boolean fresh(long now) { return sampledNanos!=0 && now-sampledNanos>=0 && now-sampledNanos<=160_000_000L; }
    public double level(int index) {
        return switch(index) { case 0 -> bass; case 1 -> lowMid; case 2 -> mid; case 3 -> highMid; case 4 -> treble; default -> 0; };
    }
}
