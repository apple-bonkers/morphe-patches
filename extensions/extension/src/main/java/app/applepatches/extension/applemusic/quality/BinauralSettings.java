package app.applepatches.extension.applemusic.quality;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;

public final class BinauralSettings {
    private BinauralSettings() {}

    public static boolean available() {
        return AudioQualityFeatures.automaticBinaural();
    }

    public static String title(Activity activity) {
        return AudioQualityStrings.text(activity, "binaural_playback");
    }

    public static void open(Activity activity) {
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
                .setTitle(title(activity))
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
