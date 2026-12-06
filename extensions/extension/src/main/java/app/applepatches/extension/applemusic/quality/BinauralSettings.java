package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.util.Log;

import app.applepatches.extension.applemusic.library.LibrarySettings;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

public final class BinauralSettings {
    private static WeakReference<Activity> owner = new WeakReference<>(null);

    private BinauralSettings() {}

    public static void attach(Activity activity) {
        owner = new WeakReference<>(activity);
    }

    public static List<?> withPreference(List<?> items) {
        WeakReference<Activity> reference = owner;
        Activity activity = reference.get();
        if (activity == null) return items;
        try {
            String title = AudioQualityStrings.text(activity, "binaural_playback");
            List<Object> result = new ArrayList<>(items);
            result.add(LibrarySettings.settingsAction(title, () -> {
                Activity current = reference.get();
                if (current != null && !current.isFinishing()) open(current);
            }));
            return result;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            Log.w("BinauralSettings", "Could not add audio preference", exception);
            return items;
        }
    }

    private static void open(Activity activity) {
        int currentMode = HeadphoneBinaural.getMode(activity);
        int checkedIndex = switch (currentMode) {
            case HeadphoneBinaural.MODE_AUTOMATIC -> 0;
            case HeadphoneBinaural.MODE_ALWAYS -> 1;
            default -> 2;
        };
        String[] choices = new String[]{
                AudioQualityStrings.text(activity, "binaural_mode_automatic"),
                AudioQualityStrings.text(activity, "binaural_mode_always"),
                AudioQualityStrings.text(activity, "binaural_mode_off")
        };
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                .setTitle(AudioQualityStrings.text(activity, "binaural_playback"))
                .setSingleChoiceItems(choices, checkedIndex, (view, which) -> {
                    int nextMode = switch (which) {
                        case 0 -> HeadphoneBinaural.MODE_AUTOMATIC;
                        case 1 -> HeadphoneBinaural.MODE_ALWAYS;
                        default -> HeadphoneBinaural.MODE_OFF;
                    };
                    HeadphoneBinaural.setMode(activity, nextMode);
                    AudioQualityController.requestQualityEntryRefresh();
                    PlaybackQualitySwitch.notifyAudioQualityChanged();
                })
                .setPositiveButton(android.R.string.ok, null);
        if (PlaybackQualitySwitch.mode() != PlaybackQualitySwitch.DEFAULT) {
            dialog.setNegativeButton(AudioQualityStrings.text(activity, "binaural_auto_quality"),
                    (view, which) -> PlaybackQualitySwitch.select(PlaybackQualitySwitch.DEFAULT));
        }
        if (Build.VERSION.SDK_INT >= 31 && !AudioQualityMonitor.hasBluetoothConnectPermission(activity)) {
            dialog.setNeutralButton(AudioQualityStrings.text(activity, "binaural_allow_bluetooth"),
                    (view, which) -> activity.requestPermissions(
                            new String[]{AudioQualityMonitor.PERM_BLUETOOTH_CONNECT}, 0x4b30));
        }
        dialog.show();
    }
}
