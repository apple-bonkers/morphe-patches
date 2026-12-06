package app.applepatches.extension.applemusic.quality;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class HeadphoneBinaural {
    static final String SPEAKERS = "speakers";
    static final String MODE = "mode";
    static final int MODE_OFF = 0;
    static final int MODE_AUTOMATIC = 1;
    static final int MODE_ALWAYS = 2;
    private static final AudioAttributes MUSIC = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build();

    private HeadphoneBinaural() {}

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("applepatches_binaural", Context.MODE_PRIVATE);
    }

    static int getMode(Context context) {
        SharedPreferences sp = preferences(context);
        if (sp.contains(MODE)) {
            int stored = sp.getInt(MODE, MODE_AUTOMATIC);
            if (stored == MODE_OFF || stored == MODE_AUTOMATIC || stored == MODE_ALWAYS) {
                return stored;
            }
            return MODE_AUTOMATIC;
        }
        return sp.getBoolean(SPEAKERS, false) ? MODE_ALWAYS : MODE_AUTOMATIC;
    }

    static void setMode(Context context, int mode) {
        preferences(context).edit()
                .putInt(MODE, mode)
                .putBoolean(SPEAKERS, mode == MODE_ALWAYS)
                .apply();
    }

    // Bound to HlsFormat.getAudioGroupId() in Apple Music.
    private static String cachedAudioGroup(Object format) {
        return null;
    }

    private static String cachedCodecs(Object format) {
        return null;
    }

    public static Map<?, ?> cachedVariants(long catalogId, Map<?, ?> variants, boolean preferBinaural) {
        boolean requireAtmos = PlaybackQualitySwitch.mode() == PlaybackQualitySwitch.ATMOS
                && PlaybackQualitySwitch.isDolbyAtmosAvailable();
        boolean hasBinaural = false;
        Map<Object, Object> matching = null;
        for (Map.Entry<?, ?> entry : variants.entrySet()) {
            String group = cachedAudioGroup(entry.getValue());
            boolean binaural = group != null && group.contains("binaural");
            hasBinaural |= binaural;
            // A stereo-only cache can be a subset of the online master. Reopen it when
            // returning to Atmos so the native cache lookup cannot pin ordinary AAC.
            boolean matches = requireAtmos ? "ec+3".equals(cachedCodecs(entry.getValue()))
                    : binaural == preferBinaural;
            if (!matches) {
                if (matching == null) matching = new LinkedHashMap<>(variants);
                matching.remove(entry.getKey());
            }
        }
        if (hasBinaural) SpatialRenditions.onManifestWithBinaural(catalogId);
        return matching == null ? variants : matching;
    }

    public static boolean preferForOutput(Context context) {
        int switchMode = PlaybackQualitySwitch.mode();
        if (switchMode == PlaybackQualitySwitch.BINAURAL) return true;
        if (switchMode != PlaybackQualitySwitch.DEFAULT || !AudioQualityFeatures.automaticBinaural()) {
            return false;
        }
        int mode = getMode(context);
        if (mode == MODE_OFF) return false;
        if (mode == MODE_ALWAYS) return true;
        if (PlaybackQualitySwitch.isDolbyAtmosAvailable()) return false;
        return isHeadphonesOrEarbudsOutput(context);
    }

    private static boolean isHeadphonesOrEarbudsOutput(Context context) {
        try {
            AudioManager manager = context.getSystemService(AudioManager.class);
            if (manager == null) return false;
            if (Build.VERSION.SDK_INT >= 33) {
                List<AudioDeviceInfo> routes = manager.getAudioDevicesForAttributes(MUSIC);
                if (routes.isEmpty()) return false;
                for (AudioDeviceInfo route : routes) {
                    if (!isHeadphoneDevice(context, route)) return false;
                }
                return true;
            }
            AudioDeviceInfo[] outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            if (outputs == null) return false;
            for (AudioDeviceInfo device : outputs) {
                if (isHeadphoneDevice(context, device)) return true;
            }
            return false;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static boolean isHeadphoneDevice(Context context, AudioDeviceInfo device) {
        switch (device.getType()) {
            case AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_BLE_HEADSET -> {
                return true;
            }
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> {
                return isBluetoothHeadphonesOrEarbuds(context, device.getAddress());
            }
            default -> {
                return false;
            }
        }
    }

    private static boolean isBluetoothHeadphonesOrEarbuds(Context context, String address) {
        if (!BluetoothAdapter.checkBluetoothAddress(address)
                || !AudioQualityMonitor.hasBluetoothConnectPermission(context)) {
            // Without BLUETOOTH_CONNECT permission we cannot inspect BluetoothClass; treat A2DP as headphones/earbuds.
            return true;
        }
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) return true;
        BluetoothClass deviceClass = adapter.getRemoteDevice(address).getBluetoothClass();
        if (deviceClass == null) return true;
        return switch (deviceClass.getDeviceClass()) {
            case BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER,
                    BluetoothClass.Device.AUDIO_VIDEO_HIFI_AUDIO,
                    BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO -> false;
            default -> true;
        };
    }
}
