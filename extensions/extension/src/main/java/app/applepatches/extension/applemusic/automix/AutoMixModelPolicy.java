package app.applepatches.extension.applemusic.automix;

import java.io.File;

final class AutoMixModelPolicy {
    static final String MODEL_DIR = "applepatches-sing";
    static final String MODEL_NAME = "UVR_MDXNET_1_9703.onnx";
    static final long MODEL_BYTES = 29_704_436L;
    static final String MODEL_URL = "https://huggingface.co/Francasio/sing-android-weights-db/resolve/"
            + "988da1f91b7941690aefa892c44cb4ffe5af8f8c/" + MODEL_NAME;
    static final String MODEL_SHA256 = "e02220e80d8253f4c2209f8924298b2b686bbdf2868b788ff5500fb9bd94aadc";
    static final int MAX_REDIRECTS = 5;

    private AutoMixModelPolicy() {}

    static File directory(File noBackupFilesDir) {
        return noBackupFilesDir == null ? null : new File(noBackupFilesDir, MODEL_DIR);
    }

    static File modelFile(File noBackupFilesDir) {
        File dir = directory(noBackupFilesDir);
        return dir == null ? null : new File(dir, MODEL_NAME);
    }

    static boolean hasExpectedSize(File model) {
        return model != null && model.isFile() && model.length() == MODEL_BYTES;
    }

    static boolean hasInstalledModel(File noBackupFilesDir) {
        return hasExpectedSize(modelFile(noBackupFilesDir));
    }

    static boolean isAllowedRedirectUrl(String protocol, String host, String userInfo) {
        return "https".equals(protocol)
                && userInfo == null
                && host != null
                && (host.equals("huggingface.co") || host.endsWith(".hf.co"));
    }

    static boolean shouldPromptOnAutoMixEnabled(
            boolean enabledNow, boolean promptAlreadyShown, boolean modelInstalled) {
        return enabledNow && !promptAlreadyShown && !modelInstalled;
    }

    static boolean shouldPromptOnAutomaticCrossfadeEnabled(
            boolean automaticEnabledNow, boolean modelInstalled) {
        return automaticEnabledNow && !modelInstalled;
    }

    static boolean shouldPromptOnCrossfadeEnabled(
            boolean crossfadeEnabledNow, boolean automaticCrossfadeOn, boolean modelInstalled) {
        return crossfadeEnabledNow && automaticCrossfadeOn && !modelInstalled;
    }
}
