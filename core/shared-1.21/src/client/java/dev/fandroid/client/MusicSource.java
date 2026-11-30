package dev.fandroid.client;

/** Explicit playback source and command routing policy. */
public enum MusicSource {
    AUTOMATIC,
    WINDOWS_MEDIA,
    SPOTIFY_ACCOUNT,
    YOUTUBE_MUSIC;

    public MusicSource next() {
        return switch (this) {
            case AUTOMATIC, YOUTUBE_MUSIC -> WINDOWS_MEDIA;
            case WINDOWS_MEDIA -> SPOTIFY_ACCOUNT;
            case SPOTIFY_ACCOUNT -> AUTOMATIC;
        };
    }
    public MusicSource previous() {
        return switch (this) {
            case AUTOMATIC, YOUTUBE_MUSIC -> SPOTIFY_ACCOUNT;
            case WINDOWS_MEDIA -> AUTOMATIC;
            case SPOTIFY_ACCOUNT -> WINDOWS_MEDIA;
        };
    }
}
