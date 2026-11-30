package dev.relaylyrics.client.studio;

import dev.relaylyrics.client.studio.world.StudioWorldView;

import java.util.List;

/**
 * Immutable read-only snapshots of 3D lyric timing, spatial, and token state.
 * Completely decoupled from Minecraft rendering classes so rules can run independently.
 */
public final class StudioContext {
    private StudioContext() { }

    /** Read-only snapshot of the current placement, not an additional world query. */
    public record GroundContext(boolean available, boolean onGround, boolean flying,
                                boolean skyMode, boolean transitioning, boolean supported,
                                double height, double clearance, StudioGroundPhysics.Settings physics) {
        public static final GroundContext EMPTY = new GroundContext(false,false,false,false,false,false,0,0,null);
        public GroundContext {
            if (!Double.isFinite(height)) { height=0; supported=false; }
            clearance=Double.isFinite(clearance)?Math.max(0,clearance):0;
        }
        public StudioGroundPhysics.Sample wordMotion(long now,long start,long end) {
            return supported && !skyMode && !transitioning
                    ? StudioGroundPhysics.sample(physics,now,start,end) : StudioGroundPhysics.Sample.REST;
        }
    }

    /** Line/cue-level context evaluated when a phrase enters or updates in the 3D scene. */
    public record LineContext(
            String cueId,
            String text,
            long startMillis,
            long endMillis,
            long songTimeMillis,
            boolean backing,
            int tokenCount,
            double distance,
            boolean openSky,
            boolean cinematic,
            String syncType,
            GroundContext ground) {
        public LineContext {
            ground = ground == null ? GroundContext.EMPTY : ground;
            syncType = syncType == null || syncType.isBlank() ? "line" : syncType;
        }

        public LineContext(
                String cueId,
                String text,
                long startMillis,
                long endMillis,
                long songTimeMillis,
                boolean backing,
                int tokenCount,
                double distance,
                boolean openSky,
                boolean cinematic) {
            this(cueId, text, startMillis, endMillis, songTimeMillis, backing, tokenCount, distance, openSky, cinematic, "line", GroundContext.EMPTY);
        }

        public LineContext(String cueId,String text,long startMillis,long endMillis,long songTimeMillis,
                           boolean backing,int tokenCount,double distance,boolean openSky,boolean cinematic,String syncType) {
            this(cueId,text,startMillis,endMillis,songTimeMillis,backing,tokenCount,distance,openSky,cinematic,syncType,GroundContext.EMPTY);
        }

        public long durationMillis() {
            return Math.max(0L, endMillis - startMillis);
        }

        public double progress() {
            long duration = durationMillis();
            if (duration <= 0) return songTimeMillis >= startMillis ? 1.0 : 0.0;
            return Math.clamp((songTimeMillis - startMillis) / (double) duration, 0.0, 1.0);
        }
    }

    /** Song-level metadata and playback snapshot exposed read-only as `song`. */
    public record SongContext(
            String trackKey,
            String title,
            String artist,
            String album,
            long songTimeMillis,
            long durationMillis,
            boolean playing,
            String syncType) {
        public static final SongContext EMPTY = new SongContext("", "", "", "", 0L, 0L, false, "none");

        public SongContext {
            trackKey = trackKey == null ? "" : trackKey;
            title = title == null ? "" : title;
            artist = artist == null ? "" : artist;
            album = album == null ? "" : album;
            syncType = syncType == null || syncType.isBlank() ? "line" : syncType;
        }

        public SongContext(
                String trackKey,
                String title,
                String artist,
                String album,
                long songTimeMillis,
                long durationMillis,
                boolean playing) {
            this(trackKey, title, artist, album, songTimeMillis, durationMillis, playing, "line");
        }

        public double progress() {
            if (durationMillis <= 0L) return 0.0;
            return Math.clamp(songTimeMillis / (double) durationMillis, 0.0, 1.0);
        }
    }

    /** Adjacent word snapshot exposed read-only as `previous` and `next`. */
    public record NeighborWord(
            String text,
            int index,
            long startMillis,
            long endMillis) {
        public static final NeighborWord EMPTY = new NeighborWord("", -1, 0L, 0L);

        public NeighborWord {
            text = text == null ? "" : text;
        }

        public boolean exists() {
            return index >= 0 && !text.isEmpty();
        }

        public long durationMillis() {
            return Math.max(0L, endMillis - startMillis);
        }
    }

    /** Token/piece-level context evaluated during per-frame rule processing. */
    public record TokenContext(
            LineContext line,
            int tokenIndex,
            int wordIndex,
            int groupIndex,
            String text,
            long startMillis,
            long endMillis,
            double sungProgress,
            double linePosition,
            boolean rtl,
            SongContext song,
            NeighborWord previous,
            NeighborWord next) {
        public TokenContext {
            text = text == null ? "" : text;
            song = song == null ? SongContext.EMPTY : song;
            previous = previous == null ? NeighborWord.EMPTY : previous;
            next = next == null ? NeighborWord.EMPTY : next;
        }

        public TokenContext(
                LineContext line,
                int tokenIndex,
                int wordIndex,
                int groupIndex,
                String text,
                long startMillis,
                long endMillis,
                double sungProgress,
                double linePosition,
                boolean rtl) {
            this(line, tokenIndex, wordIndex, groupIndex, text, startMillis, endMillis,
                    sungProgress, linePosition, rtl, SongContext.EMPTY, NeighborWord.EMPTY, NeighborWord.EMPTY);
        }

        public long durationMillis() {
            return Math.max(0L, endMillis - startMillis);
        }
    }

    /** Real syllable/segment timing snapshot inside a word when provided by the lyric source. */
    public record SegmentSnapshot(
            int index,
            String text,
            long startMillis,
            long endMillis,
            boolean realTiming) {
        public SegmentSnapshot {
            text = text == null ? "" : text;
        }
    }

    /** Measured word/piece snapshot in normalized lineHeight units for procedural composition. */
    public record MeasuredWord(
            int index,
            int tokenIndex,
            int wordIndex,
            int groupIndex,
            String text,
            long startMillis,
            long endMillis,
            double baseWidth,
            double baseHeight,
            double baseX,
            double baseY,
            double linePosition,
            boolean rtl,
            boolean realTiming,
            List<SegmentSnapshot> segments) {
        public MeasuredWord {
            text = text == null ? "" : text;
            baseWidth = Double.isFinite(baseWidth) && baseWidth > 0 ? baseWidth : 0.25;
            baseHeight = Double.isFinite(baseHeight) && baseHeight > 0 ? baseHeight : 1.0;
            baseX = Double.isFinite(baseX) ? baseX : 0.0;
            baseY = Double.isFinite(baseY) ? baseY : 0.0;
            linePosition = Double.isFinite(linePosition) ? Math.clamp(linePosition, 0.0, 1.0) : 0.0;
            segments = segments == null ? List.of() : List.copyOf(segments);
        }

        public MeasuredWord(
                int index,
                int tokenIndex,
                int wordIndex,
                int groupIndex,
                String text,
                long startMillis,
                long endMillis,
                double baseWidth,
                double baseHeight,
                double baseX,
                double baseY,
                double linePosition,
                boolean rtl) {
            this(index, tokenIndex, wordIndex, groupIndex, text, startMillis, endMillis,
                    baseWidth, baseHeight, baseX, baseY, linePosition, rtl, endMillis > startMillis, List.of());
        }

        public long durationMillis() {
            return Math.max(0L, endMillis - startMillis);
        }
    }

    /** Full phrase snapshot enabling multi-pass lookahead and procedural layout composition. */
    public record PhraseContext(
            LineContext line,
            SongContext song,
            int pageIndex,
            List<MeasuredWord> words,
            long songTimeMillis,
            StudioWorldView world,
            dev.relaylyrics.client.studio.expression.MusicTelemetry music) {
        public PhraseContext {
            song = song == null ? SongContext.EMPTY : song;
            words = words == null ? List.of() : List.copyOf(words);
            world = world == null ? StudioWorldView.EMPTY : world;
            music = music == null ? dev.relaylyrics.client.studio.expression.MusicTelemetry.UNAVAILABLE : music;
        }

        public PhraseContext(
                LineContext line,
                SongContext song,
                int pageIndex,
                List<MeasuredWord> words,
                long songTimeMillis,
                StudioWorldView world) {
            this(line, song, pageIndex, words, songTimeMillis, world,
                    dev.relaylyrics.client.studio.expression.MusicTelemetry.UNAVAILABLE);
        }

        public PhraseContext(
                LineContext line,
                SongContext song,
                int pageIndex,
                List<MeasuredWord> words,
                long songTimeMillis) {
            this(line, song, pageIndex, words, songTimeMillis, StudioWorldView.EMPTY,
                    dev.relaylyrics.client.studio.expression.MusicTelemetry.UNAVAILABLE);
        }
    }
}
