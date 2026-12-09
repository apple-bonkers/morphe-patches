package app.applepatches.extension.applemusic.automix;

import android.content.Context;

import java.util.concurrent.ConcurrentHashMap;

final class AutoMixStrings {
    private static final ConcurrentHashMap<String, Integer> ID_CACHE = new ConcurrentHashMap<>();

    private AutoMixStrings() {}

    static String text(Context context, String key, Object... args) {
        if (context == null) return fallback(key, args);
        String name = "applepatches_automix_" + key;
        Integer cached = ID_CACHE.get(name);
        int resId;
        if (cached != null) {
            resId = cached;
        } else {
            resId = context.getResources().getIdentifier(name, "string", context.getPackageName());
            ID_CACHE.putIfAbsent(name, resId);
        }
        if (resId == 0) return fallback(key, args);
        try {
            return args.length == 0 ? context.getString(resId) : context.getString(resId, args);
        } catch (RuntimeException ignored) {
            return fallback(key, args);
        }
    }

    private static String fallback(String key, Object... args) {
        return switch (key) {
            case "entry_title", "dialog_title" -> "Mixing settings";
            case "status_crossfade_on" -> format("Crossfade: On (%1$ds)", args, "Crossfade: On");
            case "status_crossfade_auto" -> "Crossfade: Auto";
            case "status_crossfade_off" -> "Crossfade: Off";
            case "status_automix_on" -> "AutoMix: On";
            case "status_automix_off" -> "AutoMix: Off";
            case "section_crossfade" -> "Crossfade";
            case "crossfade_enable" -> "Enable crossfade";
            case "crossfade_enable_summary" -> "Smoothly fade out the current track while fading in the next.";
            case "crossfade_automatic" -> "Automatic crossfade";
            case "crossfade_automatic_summary" -> "Set crossfade length automatically based on what's playing.";
            case "crossfade_duration" -> "Duration";
            case "crossfade_duration_value" -> format("%1$ds", args, "4s");
            case "smooth_skip" -> "Smooth skip";
            case "smooth_skip_summary" -> "Fade between tracks when skipping.";
            case "disable_crossfade_for" -> "Disable crossfade for…";
            case "advanced_crossfade" -> "Advanced crossfade settings";
            case "fade_curve" -> "Fade curve";
            case "fade_curve_equal_power" -> "Equal-power (Default)";
            case "fade_curve_log" -> "Logarithmic";
            case "fade_curve_linear" -> "Linear";
            case "disable_same_album" -> "Same album";
            case "disable_short_tracks" -> "Short tracks (< 1 min)";
            case "disable_spoken_word" -> "Spoken word & podcasts";
            case "section_automix" -> "AutoMix";
            case "automix_enable" -> "Enable AutoMix";
            case "automix_enable_summary" -> "Blends tracks using each track's own fade and vocal data instead of a fixed crossfade.";
            case "spectral_separation" -> "Spectral separation";
            case "spectral_separation_summary" -> format(
                    "How far the two tracks are pulled apart in frequency across a transition (%1$d%%).",
                    args, "How far the two tracks are pulled apart in frequency across a transition.");
            case "protect_vocals" -> "Protect vocals";
            case "protect_vocals_summary" -> "Shorten the mix when both tracks are singing at the same time.";
            case "beat_matching" -> "Beat matching";
            case "beat_matching_summary" -> "Nudge tempo to line the two tracks up when they are already close.";
            case "beat_align_title" -> "Align transitions to beat grid";
            case "beat_align_summary" -> "Wait for the outgoing beat boundary before starting the transition.";
            case "speed_settle_time" -> "Speed settle time";
            case "speed_settle_summary" -> format(
                    "How long playback speed takes to return to normal after a tempo-matched mix (%1$dms)",
                    args, "How long playback speed takes to return to normal after a tempo-matched mix.");
            case "disable_automix_for" -> "Disable AutoMix for…";
            case "disable_large_bpm" -> "Large BPM difference";
            case "range_title" -> "Tempo match range";
            case "range_subtle" -> "Subtle (±8%)";
            case "range_balanced" -> "Balanced (±15%)";
            case "range_wide" -> "Wide (±22%)";
            case "model_prompt_automix_title" -> "Download vocal model";
            case "model_prompt_automix_message" -> "AutoMix works best with the Sing vocal separation model (~28 MB). Download it now?";
            case "model_prompt_autocrossfade_title" -> "Advanced automatic crossfade";
            case "model_prompt_autocrossfade_message" -> "Do you want to install the model (~28 MB) for advanced automatic crossfade? It gives better crossfades.";
            case "model_prompt_download" -> "Download";
            case "model_prompt_install" -> "Install";
            case "model_prompt_not_now" -> "Not now";
            case "model_downloading_title" -> "Downloading model";
            case "model_downloading_starting" -> "Starting download…";
            case "model_downloading_progress" -> format("%1$d%% (%2$.1f / %3$.1f MB)", args, "Downloading…");
            case "model_download_complete" -> "Model installed and ready for AutoMix and Automatic crossfade.";
            case "model_download_failed" -> "Could not download the model. Check your internet connection and try again.";
            case "model_download_retry" -> "Retry";
            default -> key;
        };
    }

    private static String format(String fmt, Object[] args, String emptyFallback) {
        if (args == null || args.length == 0) return emptyFallback;
        try {
            return String.format(fmt, args);
        } catch (RuntimeException ignored) {
            return emptyFallback;
        }
    }
}
