package app.applepatches.extension.applemusic.automix;

import android.app.Activity;
import android.util.Log;

import app.applepatches.extension.applemusic.library.MusicReflection;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

public final class AutoMixSettings {
    private static final String TAG = "AppleMusicAutoMix";
    private static WeakReference<Activity> owner = new WeakReference<>(null);

    private AutoMixSettings() {}

    public static String title(Activity activity) {
        return AutoMixStrings.text(activity, "entry_title");
    }

    public static String summary(Activity activity) {
        return AutoMixPrefs.formatStatusSubtitle(activity);
    }

    public static void open(Activity activity) {
        AutoMixUi.open(activity);
    }

    public static void attach(Activity activity) {
        if (activity != null) {
            AutoMixController.initialize(activity);
            owner = new WeakReference<>(activity);
        }
    }

    public static List<?> withPreference(List<?> items) {
        Activity activity = owner.get();
        if (activity == null || activity.isFinishing()) return items;
        AutoMixController.initialize(activity);
        try {
            String title = title(activity);
            String subtitle = summary(activity);
            Object action = MusicReflection.action(() -> {
                Activity current = owner.get();
                if (current != null && !current.isFinishing()) AutoMixUi.open(current);
            });
            Object mixingRow = MusicReflection.create(
                    "com.apple.android.music.settings2.model.b$b$b",
                    title, subtitle, false, null, null, action,
                    subtitle == null ? 382 : 378);

            String nativeCrossfadeTitle = resolveNativeCrossfadeTitle(activity);
            List<Object> result = new ArrayList<>(items.size() + 1);
            boolean replaced = false;
            for (Object item : items) {
                if (!replaced && isCrossfadePreference(item, nativeCrossfadeTitle)) {
                    result.add(mixingRow);
                    replaced = true;
                } else {
                    result.add(item);
                }
            }
            if (!replaced) {
                result.add(Math.min(1, result.size()), mixingRow);
            }
            return result;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "Could not add Mixing settings preference", e);
            return items;
        }
    }

    private static String resolveNativeCrossfadeTitle(Activity activity) {
        try {
            int id = activity.getResources().getIdentifier(
                    "setting_enable_crossfade_title", "string", activity.getPackageName());
            if (id != 0) return activity.getString(id);
        } catch (RuntimeException ignored) {
        }
        return "Crossfade";
    }

    private static boolean isCrossfadePreference(Object item, String nativeCrossfadeTitle) {
        if (item == null) return false;
        try {
            Object label = item.getClass().getMethod("a").invoke(item);
            if (label instanceof String text) {
                if (text.equalsIgnoreCase(nativeCrossfadeTitle) || text.equalsIgnoreCase("Crossfade")) {
                    return true;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return false;
    }
}
