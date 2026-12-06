package app.applepatches.extension.applemusic.automix;

import android.content.Context;
import android.content.SharedPreferences;

final class AutoMixPrefs {
    private static final String PREFS_NAME = "applepatches_automix";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_BEAT_ALIGN = "beat_align";
    private static final String KEY_RANGE = "tempo_range";

    static final int RANGE_SUBTLE = 0;   // +-8%
    static final int RANGE_BALANCED = 1; // +-15%
    static final int RANGE_WIDE = 2;     // +-22%

    private AutoMixPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context ctx, boolean enabled) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    static boolean isBeatAlignEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_BEAT_ALIGN, true);
    }

    static void setBeatAlignEnabled(Context ctx, boolean enabled) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_BEAT_ALIGN, enabled).apply();
    }

    static int getTempoRange(Context ctx) {
        if (ctx == null) return RANGE_BALANCED;
        int v = prefs(ctx).getInt(KEY_RANGE, RANGE_BALANCED);
        return (v >= RANGE_SUBTLE && v <= RANGE_WIDE) ? v : RANGE_BALANCED;
    }

    static void setTempoRange(Context ctx, int range) {
        if (ctx != null) prefs(ctx).edit().putInt(KEY_RANGE, range).apply();
    }

    static double getMaxStretchRatio(Context ctx) {
        return switch (getTempoRange(ctx)) {
            case RANGE_SUBTLE -> 1.08;
            case RANGE_WIDE -> 1.22;
            default -> 1.15;
        };
    }
}
