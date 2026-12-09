package app.applepatches.extension.applemusic.automix;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;

import static org.junit.Assert.*;

public final class AutoMixModelPolicyTest {
    @Test
    public void autoMixPromptsOnlyFirstTimeWhenEnabledAndModelMissing() {
        assertTrue(AutoMixModelPolicy.shouldPromptOnAutoMixEnabled(true, false, false));
        assertFalse(AutoMixModelPolicy.shouldPromptOnAutoMixEnabled(false, false, false));
        assertFalse(AutoMixModelPolicy.shouldPromptOnAutoMixEnabled(true, true, false));
        assertFalse(AutoMixModelPolicy.shouldPromptOnAutoMixEnabled(true, false, true));
        assertFalse(AutoMixModelPolicy.shouldPromptOnAutoMixEnabled(true, true, true));
    }

    @Test
    public void automaticCrossfadePromptsWhenEnabledAndModelMissing() {
        assertTrue(AutoMixModelPolicy.shouldPromptOnAutomaticCrossfadeEnabled(true, false));
        assertFalse(AutoMixModelPolicy.shouldPromptOnAutomaticCrossfadeEnabled(false, false));
        assertFalse(AutoMixModelPolicy.shouldPromptOnAutomaticCrossfadeEnabled(true, true));
    }

    @Test
    public void crossfadeEnablePromptsOnlyWhenAutomaticIsAlsoOnAndModelMissing() {
        assertTrue(AutoMixModelPolicy.shouldPromptOnCrossfadeEnabled(true, true, false));
        assertFalse(AutoMixModelPolicy.shouldPromptOnCrossfadeEnabled(false, true, false));
        assertFalse(AutoMixModelPolicy.shouldPromptOnCrossfadeEnabled(true, false, false));
        assertFalse(AutoMixModelPolicy.shouldPromptOnCrossfadeEnabled(true, true, true));
    }

    @Test
    public void hasInstalledModelRequiresExactModelFileAndByteLength() throws IOException {
        File tempRoot = Files.createTempDirectory("automix-model-test").toFile();
        File modelDir = new File(tempRoot, AutoMixModelPolicy.MODEL_DIR);
        File modelFile = new File(modelDir, AutoMixModelPolicy.MODEL_NAME);
        try {
            assertFalse(AutoMixModelPolicy.hasInstalledModel(null));
            assertFalse(AutoMixModelPolicy.hasInstalledModel(tempRoot));

            assertTrue(modelDir.mkdirs());
            try (RandomAccessFile raf = new RandomAccessFile(modelFile, "rw")) {
                raf.setLength(1024L);
            }
            assertFalse(AutoMixModelPolicy.hasInstalledModel(tempRoot));

            try (RandomAccessFile raf = new RandomAccessFile(modelFile, "rw")) {
                raf.setLength(AutoMixModelPolicy.MODEL_BYTES);
            }
            assertTrue(AutoMixModelPolicy.hasInstalledModel(tempRoot));
        } finally {
            if (modelFile.exists()) modelFile.delete();
            if (modelDir.exists()) modelDir.delete();
            if (tempRoot.exists()) tempRoot.delete();
        }
    }

    @Test
    public void redirectAllowlistAcceptsOnlyTrustedHuggingFaceHttpsHosts() {
        assertTrue(AutoMixModelPolicy.isAllowedRedirectUrl("https", "huggingface.co", null));
        assertTrue(AutoMixModelPolicy.isAllowedRedirectUrl("https", "cdn-lfs.hf.co", null));
        assertTrue(AutoMixModelPolicy.isAllowedRedirectUrl("https", "cas-bridge.xethub.hf.co", null));

        assertFalse(AutoMixModelPolicy.isAllowedRedirectUrl("http", "huggingface.co", null));
        assertFalse(AutoMixModelPolicy.isAllowedRedirectUrl("https", "huggingface.co", "user:pass"));
        assertFalse(AutoMixModelPolicy.isAllowedRedirectUrl("https", "evil.example.com", null));
        assertFalse(AutoMixModelPolicy.isAllowedRedirectUrl("https", null, null));
    }
}
