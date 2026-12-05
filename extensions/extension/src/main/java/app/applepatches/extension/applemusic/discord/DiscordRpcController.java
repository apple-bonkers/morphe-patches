package app.applepatches.extension.applemusic.discord;

import android.app.Activity;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.PlaybackState;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

public final class DiscordRpcController {
    private static final String TAG = "AppleMusicDiscordRpc";

    private static final DiscordGatewayClient GATEWAY = new DiscordGatewayClient();
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ApplepatchesDiscordMeta");
        t.setDaemon(true);
        return t;
    });
    private static final AtomicLong TRACK_SEQ = new AtomicLong(0L);

    private static volatile Context appContext;
    private static volatile WeakReference<Activity> settingsOwner = new WeakReference<>(null);

    private static volatile String lastTitle = "";
    private static volatile String lastArtist = "";
    private static volatile String lastAlbum = "";
    private static volatile String lastMediaId = "";
    private static volatile String lastArtUri = "";
    private static volatile long lastDurationMs = 0L;
    private static volatile long lastPositionMs = 0L;
    private static volatile boolean lastIsPlaying = false;
    private static volatile boolean lastStopped = true;
    private static volatile String lastLargeImageAsset = "";
    private static volatile String lastTrackUrl = "";

    private DiscordRpcController() {}

    public static void initialize(Context ctx) {
        if (ctx != null && appContext == null) {
            appContext = ctx.getApplicationContext();
        }
    }

    public static void attachSettings(Object fragment) {
        Activity act = DiscordRpcReflection.getActivity(fragment);
        if (act != null) {
            initialize(act);
            settingsOwner = new WeakReference<>(act);
        }
    }

    public static List<?> withSettings(List<?> items) {
        Activity act = settingsOwner.get();
        if (act == null || act.isFinishing()) return items;
        initialize(act);
        try {
            final WeakReference<Activity> ref = settingsOwner;
            Object category = DiscordRpcReflection.createSettingsCategory(
                    DiscordRpcStrings.text(act, "settings_category"),
                    DiscordRpcStrings.text(act, "settings_entry"),
                    () -> {
                        Activity current = ref.get();
                        if (current != null && !current.isFinishing()) {
                            DiscordRpcUi.openSettings(current);
                        }
                    }
            );
            List<Object> result = new ArrayList<>(items);
            result.add(Math.min(2, result.size()), category);
            return result;
        } catch (Throwable t) {
            Log.w(TAG, "Could not add Discord RPC settings category", t);
            return items;
        }
    }

    public static void onMetadata(Object metadataObj) {
        if (!(metadataObj instanceof MediaMetadata)) return;
        MediaMetadata meta = (MediaMetadata) metadataObj;

        String title = nonNull(meta.getString(MediaMetadata.METADATA_KEY_TITLE));
        String artist = nonNull(meta.getString(MediaMetadata.METADATA_KEY_ARTIST));
        if (artist.isEmpty()) {
            artist = nonNull(meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST));
        }
        String album = nonNull(meta.getString(MediaMetadata.METADATA_KEY_ALBUM));
        String mediaId = nonNull(meta.getString(MediaMetadata.METADATA_KEY_MEDIA_ID));
        String artUri = firstNonEmpty(
                meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI),
                meta.getString(MediaMetadata.METADATA_KEY_ART_URI),
                meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
        );
        long durationMs = Math.max(0L, meta.getLong(MediaMetadata.METADATA_KEY_DURATION));

        boolean trackChanged = !title.equals(lastTitle)
                || !artist.equals(lastArtist)
                || !mediaId.equals(lastMediaId)
                || !artUri.equals(lastArtUri);

        lastTitle = title;
        lastArtist = artist;
        lastAlbum = album;
        lastMediaId = mediaId;
        lastArtUri = artUri;
        lastDurationMs = durationMs;

        if (trackChanged) {
            lastLargeImageAsset = "";
            lastTrackUrl = "";
            resolveAssetsAndPushAsync();
        } else {
            pushCurrentPresence();
        }
    }

    public static void onPlaybackState(Object stateObj) {
        if (!(stateObj instanceof PlaybackState)) return;
        PlaybackState state = (PlaybackState) stateObj;
        int st = state.getState();

        if (st == PlaybackState.STATE_NONE || st == PlaybackState.STATE_STOPPED || st == PlaybackState.STATE_ERROR) {
            lastIsPlaying = false;
            lastStopped = true;
            GATEWAY.clearPresence();
            return;
        }

        lastStopped = false;
        lastIsPlaying = (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING);
        lastPositionMs = Math.max(0L, state.getPosition());
        pushCurrentPresence();
    }

    static DiscordGatewayClient.Status getGatewayStatus() {
        return GATEWAY.getStatus();
    }

    static void setStatusListener(DiscordGatewayClient.StatusListener listener) {
        GATEWAY.setStatusListener(listener);
    }

    static void refreshFromPrefs(Context ctx) {
        if (ctx != null) initialize(ctx);
        Context c = appContext;
        if (c == null || !DiscordRpcPrefs.isEnabled(c) || !DiscordRpcPrefs.isSignedIn(c)) {
            GATEWAY.disconnect();
            return;
        }
        if (lastStopped || lastTitle.isEmpty()) {
            GATEWAY.clearPresence();
            return;
        }
        if (lastLargeImageAsset.isEmpty() && lastTrackUrl.isEmpty()) {
            resolveAssetsAndPushAsync();
        } else {
            pushCurrentPresence();
        }
    }

    private static void resolveAssetsAndPushAsync() {
        final Context ctx = appContext;
        if (ctx == null || !DiscordRpcPrefs.isEnabled(ctx) || !DiscordRpcPrefs.isSignedIn(ctx)) {
            return;
        }
        final long seq = TRACK_SEQ.incrementAndGet();
        final String token = DiscordRpcPrefs.getToken(ctx);
        final String title = lastTitle;
        final String artist = lastArtist;
        final String mediaId = lastMediaId;
        final String artUri = lastArtUri;

        // Push immediately with text so presence updates right away, then enrich with artwork/URL.
        pushCurrentPresence();

        if (title.isEmpty()) return;
        EXECUTOR.execute(() -> {
            DiscordArtworkResolver.TrackAssets assets =
                    DiscordArtworkResolver.resolve(token, mediaId, title, artist, artUri);
            if (TRACK_SEQ.get() != seq) return;
            lastLargeImageAsset = assets.discordImageAsset;
            lastTrackUrl = assets.trackUrl;
            pushCurrentPresence();
        });
    }

    private static void pushCurrentPresence() {
        Context ctx = appContext;
        if (ctx == null || !DiscordRpcPrefs.isEnabled(ctx) || !DiscordRpcPrefs.isSignedIn(ctx)) {
            return;
        }
        if (lastStopped || lastTitle.isEmpty()) {
            GATEWAY.clearPresence();
            return;
        }
        String token = DiscordRpcPrefs.getToken(ctx);
        DiscordGatewayClient.PresenceData data = new DiscordGatewayClient.PresenceData(
                lastTitle,
                lastArtist,
                lastAlbum,
                lastDurationMs,
                lastPositionMs,
                lastIsPlaying,
                lastLargeImageAsset,
                lastTrackUrl
        );
        DiscordGatewayClient.Options options = new DiscordGatewayClient.Options(
                DiscordRpcPrefs.isClearOnPause(ctx),
                DiscordRpcPrefs.isShowArtwork(ctx),
                DiscordRpcPrefs.isShowTimestamps(ctx),
                DiscordRpcPrefs.isShowAlbum(ctx),
                DiscordRpcPrefs.isShowButton(ctx)
        );
        GATEWAY.updatePresence(token, data, options);
    }

    private static String nonNull(String s) {
        return s == null ? "" : s.trim();
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v.trim();
        }
        return "";
    }
}
