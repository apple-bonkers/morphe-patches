package app.applepatches.extension.applemusic.automix;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.util.Log;

import app.applepatches.extension.applemusic.library.LibrarySettings;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

public final class AutoMixSettings {
    private static final String TAG = "AppleMusicAutoMix";
    private static WeakReference<Activity> owner = new WeakReference<>(null);

    private AutoMixSettings() {}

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
            String title = str(activity, "entry_title", "AutoMix (BPM beat matching)");
            List<Object> result = new ArrayList<>(items);
            result.add(LibrarySettings.settingsAction(title, () -> {
                Activity current = owner.get();
                if (current != null && !current.isFinishing()) open(current);
            }));
            return result;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "Could not add AutoMix audio preference", e);
            return items;
        }
    }

    private static void open(Activity activity) {
        String[] items = new String[]{
                str(activity, "enable_title", "Enable AutoMix (BPM beat matching)"),
                str(activity, "beat_align_title", "Align transitions to beat grid")
        };
        boolean[] checked = new boolean[]{
                AutoMixPrefs.isEnabled(activity),
                AutoMixPrefs.isBeatAlignEnabled(activity)
        };
        new AlertDialog.Builder(activity)
                .setTitle(str(activity, "dialog_title", "AutoMix"))
                .setMultiChoiceItems(items, checked, (d, which, isChecked) -> {
                    if (which == 0) {
                        AutoMixPrefs.setEnabled(activity, isChecked);
                    } else if (which == 1) {
                        AutoMixPrefs.setBeatAlignEnabled(activity, isChecked);
                    }
                })
                .setNeutralButton(rangeButtonLabel(activity), (d, w) -> openTempoRangeDialog(activity))
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private static void openTempoRangeDialog(Activity activity) {
        String[] choices = new String[]{
                str(activity, "range_subtle", "Subtle (±8%)"),
                str(activity, "range_balanced", "Balanced (±15%)"),
                str(activity, "range_wide", "Wide (±22%)")
        };
        int current = AutoMixPrefs.getTempoRange(activity);
        new AlertDialog.Builder(activity)
                .setTitle(str(activity, "range_title", "Tempo match range"))
                .setSingleChoiceItems(choices, current, (d, which) -> AutoMixPrefs.setTempoRange(activity, which))
                .setPositiveButton(android.R.string.ok, (d, w) -> open(activity))
                .show();
    }

    private static String rangeButtonLabel(Context ctx) {
        return switch (AutoMixPrefs.getTempoRange(ctx)) {
            case AutoMixPrefs.RANGE_SUBTLE -> str(ctx, "range_btn_subtle", "Range: ±8%");
            case AutoMixPrefs.RANGE_WIDE -> str(ctx, "range_btn_wide", "Range: ±22%");
            default -> str(ctx, "range_btn_balanced", "Range: ±15%");
        };
    }

    private static String str(Context ctx, String suffix, String fallback) {
        try {
            int id = ctx.getResources().getIdentifier("applepatches_automix_" + suffix, "string", ctx.getPackageName());
            return id != 0 ? ctx.getString(id) : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }
}
