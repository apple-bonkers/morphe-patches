package app.applepatches.extension.applemusic.automix;

import android.content.Context;
import android.content.SharedPreferences;

final class AutoMixPrefs {
    private static final String PREFS_NAME = "applepatches_automix";

    // Crossfade keys
    private static final String KEY_CROSSFADE_ENABLED = "crossfade_enabled";
    private static final String KEY_CROSSFADE_AUTOMATIC = "crossfade_automatic";
    private static final String KEY_CROSSFADE_DURATION = "crossfade_duration";
    private static final String KEY_SMOOTH_SKIP = "smooth_skip";
    private static final String KEY_CF_DISABLE_SAME_ALBUM = "cf_disable_same_album";
    private static final String KEY_CF_DISABLE_SHORT = "cf_disable_short";
    private static final String KEY_CF_DISABLE_SPOKEN = "cf_disable_spoken";
    private static final String KEY_FADE_CURVE = "fade_curve";

    // AutoMix keys
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_SPECTRAL_SEPARATION = "spectral_separation";
    private static final String KEY_PROTECT_VOCALS = "protect_vocals";
    private static final String KEY_BEAT_MATCHING = "beat_matching";
    private static final String KEY_BEAT_ALIGN = "beat_align";
    private static final String KEY_SPEED_SETTLE_MS = "speed_settle_ms";
    private static final String KEY_RANGE = "tempo_range";
    private static final String KEY_AM_DISABLE_SAME_ALBUM = "am_disable_same_album";
    private static final String KEY_AM_DISABLE_SHORT = "am_disable_short";
    private static final String KEY_AM_DISABLE_LARGE_BPM = "am_disable_large_bpm";
    private static final String KEY_AUTOMIX_MODEL_PROMPT_SHOWN = "automix_model_prompt_shown";

    // Apple Music native Crossfade SharedPreferences keys (MediaPlaybackPreferences)
    // crossFadeState: 0 = Automatic / Seamless (AutoMix), 1 = Fixed duration, 2 = Off
    private static final String AM_KEY_CROSSFADE_STATE = "key_crossfade_state";
    private static final String AM_KEY_CROSSFADE_DURATION = "crossfade_duration";
    static final int AM_STATE_AUTO = 0;
    static final int AM_STATE_MANUAL = 1;
    static final int AM_STATE_OFF = 2;

    static final int RANGE_SUBTLE = 0;   // +-8%
    static final int RANGE_BALANCED = 1; // +-15%
    static final int RANGE_WIDE = 2;     // +-22%

    static final int CURVE_EQUAL_POWER = 0;
    static final int CURVE_LOGARITHMIC = 1;
    static final int CURVE_LINEAR = 2;

    private AutoMixPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static SharedPreferences appleDefaultPrefs(Context ctx) {
        Context app = ctx.getApplicationContext();
        return app.getSharedPreferences(app.getPackageName() + "_preferences", Context.MODE_PRIVATE);
    }

    // ---- Crossfade ----

    static boolean isCrossfadeEnabled(Context ctx) {
        if (ctx == null) return false;
        SharedPreferences sp = prefs(ctx);
        if (sp.contains(KEY_CROSSFADE_ENABLED)) {
            return sp.getBoolean(KEY_CROSSFADE_ENABLED, true);
        }
        try {
            SharedPreferences am = appleDefaultPrefs(ctx);
            if (am.contains(AM_KEY_CROSSFADE_STATE)) {
                return am.getInt(AM_KEY_CROSSFADE_STATE, AM_STATE_OFF) != AM_STATE_OFF;
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    static void setCrossfadeEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return;
        prefs(ctx).edit().putBoolean(KEY_CROSSFADE_ENABLED, enabled).apply();
        syncAppleCrossfadePrefs(ctx);
    }

    static boolean isCrossfadeAutomatic(Context ctx) {
        if (ctx == null) return true;
        SharedPreferences sp = prefs(ctx);
        if (sp.contains(KEY_CROSSFADE_AUTOMATIC)) {
            return sp.getBoolean(KEY_CROSSFADE_AUTOMATIC, true);
        }
        try {
            SharedPreferences am = appleDefaultPrefs(ctx);
            if (am.contains(AM_KEY_CROSSFADE_STATE)) {
                return am.getInt(AM_KEY_CROSSFADE_STATE, AM_STATE_AUTO) == AM_STATE_AUTO;
            }
        } catch (RuntimeException ignored) {
        }
        return true;
    }

    static void setCrossfadeAutomatic(Context ctx, boolean automatic) {
        if (ctx == null) return;
        prefs(ctx).edit().putBoolean(KEY_CROSSFADE_AUTOMATIC, automatic).apply();
        syncAppleCrossfadePrefs(ctx);
    }

    static int getCrossfadeDurationSec(Context ctx) {
        if (ctx == null) return 4;
        SharedPreferences sp = prefs(ctx);
        if (sp.contains(KEY_CROSSFADE_DURATION)) {
            return clamp(sp.getInt(KEY_CROSSFADE_DURATION, 4), 1, 12);
        }
        try {
            SharedPreferences am = appleDefaultPrefs(ctx);
            if (am.contains(AM_KEY_CROSSFADE_DURATION)) {
                return clamp(am.getInt(AM_KEY_CROSSFADE_DURATION, 4), 1, 12);
            }
        } catch (RuntimeException ignored) {
        }
        return 4;
    }

    static void setCrossfadeDurationSec(Context ctx, int sec) {
        if (ctx == null) return;
        int clamped = clamp(sec, 1, 12);
        prefs(ctx).edit().putInt(KEY_CROSSFADE_DURATION, clamped).apply();
        syncAppleCrossfadePrefs(ctx);
    }

    static int getAppleCrossfadeState(Context ctx) {
        if (ctx == null) return AM_STATE_OFF;
        boolean cfOn = isCrossfadeEnabled(ctx);
        boolean amOn = isEnabled(ctx);
        if (amOn || (cfOn && isCrossfadeAutomatic(ctx))) return AM_STATE_AUTO;
        return cfOn ? AM_STATE_MANUAL : AM_STATE_OFF;
    }

    static void syncAppleCrossfadePrefs(Context ctx) {
        if (ctx == null) return;
        try {
            int state = getAppleCrossfadeState(ctx);
            int dur = getCrossfadeDurationSec(ctx);
            SharedPreferences.Editor ed = appleDefaultPrefs(ctx).edit();
            ed.putInt(AM_KEY_CROSSFADE_STATE, state);
            ed.putInt(AM_KEY_CROSSFADE_DURATION, dur);
            ed.apply();
            AutoMixController.syncActiveFadeControl(ctx);
        } catch (RuntimeException ignored) {
        }
    }

    static boolean isSmoothSkipEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_SMOOTH_SKIP, true);
    }

    static void setSmoothSkipEnabled(Context ctx, boolean enabled) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_SMOOTH_SKIP, enabled).apply();
    }

    static boolean isDisableCrossfadeSameAlbum(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_CF_DISABLE_SAME_ALBUM, true);
    }

    static void setDisableCrossfadeSameAlbum(Context ctx, boolean v) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_CF_DISABLE_SAME_ALBUM, v).apply();
    }

    static boolean isDisableCrossfadeShortTracks(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_CF_DISABLE_SHORT, true);
    }

    static void setDisableCrossfadeShortTracks(Context ctx, boolean v) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_CF_DISABLE_SHORT, v).apply();
    }

    static boolean isDisableCrossfadeSpoken(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_CF_DISABLE_SPOKEN, true);
    }

    static void setDisableCrossfadeSpoken(Context ctx, boolean v) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_CF_DISABLE_SPOKEN, v).apply();
    }

    static int getFadeCurve(Context ctx) {
        if (ctx == null) return CURVE_EQUAL_POWER;
        return clamp(prefs(ctx).getInt(KEY_FADE_CURVE, CURVE_EQUAL_POWER), CURVE_EQUAL_POWER, CURVE_LINEAR);
    }

    static void setFadeCurve(Context ctx, int curve) {
        if (ctx != null) prefs(ctx).edit().putInt(KEY_FADE_CURVE, clamp(curve, CURVE_EQUAL_POWER, CURVE_LINEAR)).apply();
    }

    // ---- AutoMix ----

    static boolean isEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_ENABLED, true);
    }

    static void setEnabled(Context ctx, boolean enabled) {
        if (ctx == null) return;
        prefs(ctx).edit().putBoolean(KEY_ENABLED, enabled).apply();
        syncAppleCrossfadePrefs(ctx);
    }

    static int getSpectralSeparation(Context ctx) {
        if (ctx == null) return 70;
        return clamp(prefs(ctx).getInt(KEY_SPECTRAL_SEPARATION, 70), 0, 100);
    }

    static void setSpectralSeparation(Context ctx, int percent) {
        if (ctx != null) prefs(ctx).edit().putInt(KEY_SPECTRAL_SEPARATION, clamp(percent, 0, 100)).apply();
    }

    static boolean isProtectVocalsEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_PROTECT_VOCALS, true);
    }

    static void setProtectVocalsEnabled(Context ctx, boolean enabled) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_PROTECT_VOCALS, enabled).apply();
    }

    static boolean isBeatMatchingEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_BEAT_MATCHING, true);
    }

    static void setBeatMatchingEnabled(Context ctx, boolean enabled) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_BEAT_MATCHING, enabled).apply();
    }

    static boolean isBeatAlignEnabled(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_BEAT_ALIGN, true);
    }

    static void setBeatAlignEnabled(Context ctx, boolean enabled) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_BEAT_ALIGN, enabled).apply();
    }

    static int getSpeedSettleMs(Context ctx) {
        if (ctx == null) return 5000;
        return clamp(prefs(ctx).getInt(KEY_SPEED_SETTLE_MS, 5000), 1000, 10000);
    }

    static void setSpeedSettleMs(Context ctx, int ms) {
        if (ctx != null) prefs(ctx).edit().putInt(KEY_SPEED_SETTLE_MS, clamp(ms, 1000, 10000)).apply();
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

    static boolean isDisableAutoMixSameAlbum(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_AM_DISABLE_SAME_ALBUM, true);
    }

    static void setDisableAutoMixSameAlbum(Context ctx, boolean v) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_AM_DISABLE_SAME_ALBUM, v).apply();
    }

    static boolean isDisableAutoMixShortTracks(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_AM_DISABLE_SHORT, true);
    }

    static void setDisableAutoMixShortTracks(Context ctx, boolean v) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_AM_DISABLE_SHORT, v).apply();
    }

    static boolean isDisableAutoMixLargeBpm(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_AM_DISABLE_LARGE_BPM, true);
    }

    static void setDisableAutoMixLargeBpm(Context ctx, boolean v) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_AM_DISABLE_LARGE_BPM, v).apply();
    }

    static boolean hasShownAutoMixModelPrompt(Context ctx) {
        return ctx != null && prefs(ctx).getBoolean(KEY_AUTOMIX_MODEL_PROMPT_SHOWN, false);
    }

    static void setAutoMixModelPromptShown(Context ctx, boolean shown) {
        if (ctx != null) prefs(ctx).edit().putBoolean(KEY_AUTOMIX_MODEL_PROMPT_SHOWN, shown).apply();
    }

    static String formatStatusSubtitle(Context ctx) {
        boolean cf = isCrossfadeEnabled(ctx);
        boolean am = isEnabled(ctx);
        int dur = getCrossfadeDurationSec(ctx);
        String cfPart;
        if (!cf) {
            cfPart = AutoMixStrings.text(ctx, "status_crossfade_off");
        } else if (isCrossfadeAutomatic(ctx)) {
            cfPart = AutoMixStrings.text(ctx, "status_crossfade_auto");
        } else {
            cfPart = AutoMixStrings.text(ctx, "status_crossfade_on", dur);
        }
        String amPart = am
                ? AutoMixStrings.text(ctx, "status_automix_on")
                : AutoMixStrings.text(ctx, "status_automix_off");
        return cfPart + " · " + amPart;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
