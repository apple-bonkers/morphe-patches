package app.applepatches.extension.applemusic.discord;

import android.content.Context;
import android.content.SharedPreferences;

final class DiscordRpcPrefs {
    private static final String PREFS_NAME = "applepatches_discord_rpc";

    private static final String KEY_TOKEN = "token";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_CLEAR_ON_PAUSE = "clear_on_pause";
    private static final String KEY_SHOW_ARTWORK = "show_artwork";
    private static final String KEY_SHOW_TIMESTAMPS = "show_timestamps";
    private static final String KEY_SHOW_ALBUM = "show_album";
    private static final String KEY_SHOW_BUTTON = "show_button";

    private DiscordRpcPrefs() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    static String getToken(Context context) {
        if (context == null) return "";
        String val = prefs(context).getString(KEY_TOKEN, "");
        return val == null ? "" : val.trim();
    }

    static void setToken(Context context, String token) {
        if (context == null) return;
        prefs(context).edit().putString(KEY_TOKEN, token == null ? "" : token.trim()).apply();
    }

    static String getUsername(Context context) {
        if (context == null) return "";
        String val = prefs(context).getString(KEY_USERNAME, "");
        return val == null ? "" : val.trim();
    }

    static void setUsername(Context context, String username) {
        if (context == null) return;
        prefs(context).edit().putString(KEY_USERNAME, username == null ? "" : username.trim()).apply();
    }

    static void clearAccount(Context context) {
        if (context == null) return;
        prefs(context).edit().remove(KEY_TOKEN).remove(KEY_USERNAME).apply();
    }

    static boolean isSignedIn(Context context) {
        return !getToken(context).isEmpty();
    }

    static boolean isEnabled(Context context) {
        return context != null && prefs(context).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context context, boolean value) {
        if (context == null) return;
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply();
    }

    static boolean isClearOnPause(Context context) {
        return context == null || prefs(context).getBoolean(KEY_CLEAR_ON_PAUSE, true);
    }

    static void setClearOnPause(Context context, boolean value) {
        if (context == null) return;
        prefs(context).edit().putBoolean(KEY_CLEAR_ON_PAUSE, value).apply();
    }

    static boolean isShowArtwork(Context context) {
        return context == null || prefs(context).getBoolean(KEY_SHOW_ARTWORK, true);
    }

    static void setShowArtwork(Context context, boolean value) {
        if (context == null) return;
        prefs(context).edit().putBoolean(KEY_SHOW_ARTWORK, value).apply();
    }

    static boolean isShowTimestamps(Context context) {
        return context == null || prefs(context).getBoolean(KEY_SHOW_TIMESTAMPS, true);
    }

    static void setShowTimestamps(Context context, boolean value) {
        if (context == null) return;
        prefs(context).edit().putBoolean(KEY_SHOW_TIMESTAMPS, value).apply();
    }

    static boolean isShowAlbum(Context context) {
        return context == null || prefs(context).getBoolean(KEY_SHOW_ALBUM, true);
    }

    static void setShowAlbum(Context context, boolean value) {
        if (context == null) return;
        prefs(context).edit().putBoolean(KEY_SHOW_ALBUM, value).apply();
    }

    static boolean isShowButton(Context context) {
        return context == null || prefs(context).getBoolean(KEY_SHOW_BUTTON, true);
    }

    static void setShowButton(Context context, boolean value) {
        if (context == null) return;
        prefs(context).edit().putBoolean(KEY_SHOW_BUTTON, value).apply();
    }
}
