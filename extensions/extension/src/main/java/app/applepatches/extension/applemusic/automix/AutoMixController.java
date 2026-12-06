package app.applepatches.extension.applemusic.automix;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

public final class AutoMixController {
    private static final String TAG = "AppleMusicAutoMix";

    private static final class TransitionState {
        AutoMixMath.TempoPlan plan = AutoMixMath.TempoPlan.NONE;
        int[] outBeatsMs;
        long deferStartSinceMs = 0L;
        long lastParamUpdateMs = 0L;
        float lastOutSpeed = 1.0f;
        float lastInSpeed = 1.0f;
        boolean modifiedRenderers = false;
    }

    private static volatile Context appContext;
    private static final Map<Object, TransitionState> STATES =
            Collections.synchronizedMap(new WeakHashMap<>());

    // Cached reflection handles
    private static volatile boolean reflectionReady;
    private static Method getAudioAnalysisMethod;
    private static Field renderersField;
    private static Field fadeOutLevelField;
    private static Field fadeInLevelField;
    private static Field fadeOutHolderField;
    private static Field fadeInHolderField;
    private static Method getRendererIdxMethod;
    private static Method setPlaybackParamsMethod;
    private static Constructor<?> playbackParamsCtor;
    private static Object defaultPlaybackParams;

    private AutoMixController() {}

    public static void initialize(Context ctx) {
        if (ctx != null && appContext == null) {
            appContext = ctx.getApplicationContext();
        }
    }

    /**
     * Hooked after PlayerAudioFadeControl.setComposerTransition(outItem, inItem).
     * Reads Apple Music's server-side AudioAnalysis (BPM + beat grid) for both tracks.
     */
    public static void onTransitionPrepared(Object fadeControl, Object outItem, Object inItem) {
        Context ctx = appContext;
        if (fadeControl == null || outItem == null || inItem == null) return;
        if (ctx != null && !AutoMixPrefs.isEnabled(ctx)) {
            STATES.remove(fadeControl);
            return;
        }
        try {
            ensureReflection(fadeControl);
            if (getAudioAnalysisMethod == null) return;

            Object outAnalysis = getAudioAnalysisMethod.invoke(fadeControl, outItem);
            Object inAnalysis = getAudioAnalysisMethod.invoke(fadeControl, inItem);
            if (outAnalysis == null || inAnalysis == null) {
                STATES.remove(fadeControl);
                return;
            }

            double outBpm = readBpm(outAnalysis, true);
            double inBpm = readBpm(inAnalysis, false);
            double maxStretch = ctx != null ? AutoMixPrefs.getMaxStretchRatio(ctx) : AutoMixMath.DEFAULT_MAX_STRETCH;
            AutoMixMath.TempoPlan plan = AutoMixMath.computeTempoPlan(outBpm, inBpm, maxStretch);

            TransitionState state = new TransitionState();
            state.plan = plan;
            state.outBeatsMs = readBeatsMs(outAnalysis);
            STATES.put(fadeControl, state);

            if (plan.active) {
                Log.d(TAG, String.format(
                        "AutoMix plan ready: %.1f BPM -> %.1f BPM (eff=%.1f, initInSpeed=%.3f, beats=%d)",
                        outBpm, inBpm, plan.effectiveInBpm, plan.initialInSpeed,
                        state.outBeatsMs != null ? state.outBeatsMs.length : 0));
            }
        } catch (Throwable t) {
            Log.w(TAG, "AutoMix transition preparation failed", t);
        }
    }

    /**
     * Hooked at the start of PlayerAudioFadeControl.maybeStartCrossFading(outHolder, inHolder, positionUs).
     * Returns true to defer crossfade start briefly until the next outgoing beat lands.
     */
    public static boolean shouldDeferStartForBeat(
            Object fadeControl, Object outHolder, Object inHolder, long positionUs) {
        Context ctx = appContext;
        if (fadeControl == null || ctx == null
                || !AutoMixPrefs.isEnabled(ctx) || !AutoMixPrefs.isBeatAlignEnabled(ctx)) {
            return false;
        }
        TransitionState state = STATES.get(fadeControl);
        if (state == null || !state.plan.active || state.outBeatsMs == null || state.outBeatsMs.length == 0) {
            return false;
        }
        long nowMs = SystemClock.elapsedRealtime();
        if (state.deferStartSinceMs == 0L) {
            state.deferStartSinceMs = nowMs;
        } else if (nowMs - state.deferStartSinceMs >= AutoMixMath.MAX_BEAT_ALIGN_DELAY_MS) {
            // Safety cap: never stall a transition beyond one beat window.
            return false;
        }
        long posMs = positionUs / 1000L;
        long delayMs = AutoMixMath.beatAlignDelayMs(posMs, state.outBeatsMs, state.plan.outBpm);
        return delayMs > 0L;
    }

    /**
     * Hooked into PlayerAudioFadeControl.doCrossFade(outHolder, inHolder, positionUs).
     * Ramps outgoing and incoming renderer playback speeds in beat-locked sync while preserving pitch (1.0f).
     */
    public static void onCrossFadeTick(
            Object fadeControl, Object outHolder, Object inHolder, long positionUs) {
        Context ctx = appContext;
        if (fadeControl == null || outHolder == null || inHolder == null) return;
        if (ctx != null && !AutoMixPrefs.isEnabled(ctx)) return;
        TransitionState state = STATES.get(fadeControl);
        if (state == null || !state.plan.active) return;

        try {
            ensureReflection(fadeControl);
            if (renderersField == null || getRendererIdxMethod == null || setPlaybackParamsMethod == null) return;

            float inLvl = fadeInLevelField != null ? fadeInLevelField.getFloat(fadeControl) : 0f;
            float outLvl = fadeOutLevelField != null ? fadeOutLevelField.getFloat(fadeControl) : 1f;
            float progress = computeProgress(inLvl, outLvl);

            AutoMixMath.SpeedPair speeds = progress >= 0.99f
                    ? AutoMixMath.SpeedPair.UNITY
                    : AutoMixMath.speedsAtProgress(state.plan, progress);

            long nowMs = SystemClock.elapsedRealtime();
            boolean changedEnough = Math.abs(speeds.outSpeed - state.lastOutSpeed) >= 0.004f
                    || Math.abs(speeds.inSpeed - state.lastInSpeed) >= 0.004f;
            if (state.modifiedRenderers && !changedEnough && (nowMs - state.lastParamUpdateMs) < 50L) {
                return;
            }

            Object[] renderers = (Object[]) renderersField.get(fadeControl);
            if (renderers == null) return;

            int outIdx = (Integer) getRendererIdxMethod.invoke(outHolder);
            int inIdx = (Integer) getRendererIdxMethod.invoke(inHolder);
            applySpeed(renderers, outIdx, speeds.outSpeed);
            applySpeed(renderers, inIdx, speeds.inSpeed);

            state.lastOutSpeed = speeds.outSpeed;
            state.lastInSpeed = speeds.inSpeed;
            state.lastParamUpdateMs = nowMs;
            state.modifiedRenderers = true;
        } catch (Throwable t) {
            Log.w(TAG, "AutoMix tick failed", t);
        }
    }

    /**
     * Hooked at the start of PlayerAudioFadeControl.reset().
     * Restores both crossfade renderers to 1.0x speed / 1.0x pitch.
     */
    public static void onReset(Object fadeControl) {
        if (fadeControl == null) return;
        TransitionState state = STATES.remove(fadeControl);
        if (state == null || !state.modifiedRenderers) return;
        try {
            ensureReflection(fadeControl);
            if (renderersField == null || getRendererIdxMethod == null || setPlaybackParamsMethod == null) return;
            Object[] renderers = (Object[]) renderersField.get(fadeControl);
            if (renderers == null) return;

            Object outHolder = fadeOutHolderField != null ? fadeOutHolderField.get(fadeControl) : null;
            Object inHolder = fadeInHolderField != null ? fadeInHolderField.get(fadeControl) : null;
            if (outHolder != null) {
                applySpeed(renderers, (Integer) getRendererIdxMethod.invoke(outHolder), 1.0f);
            }
            if (inHolder != null) {
                applySpeed(renderers, (Integer) getRendererIdxMethod.invoke(inHolder), 1.0f);
            }
        } catch (Throwable t) {
            Log.w(TAG, "AutoMix reset failed", t);
        }
    }

    private static float computeProgress(float inLevel, float outLevel) {
        float clampedIn = Math.max(0.0f, Math.min(1.0f, inLevel));
        float clampedOut = Math.max(0.0f, Math.min(1.0f, outLevel));
        float sum = clampedIn + clampedOut;
        if (sum > 0.001f) {
            return clampedIn / sum;
        }
        return clampedIn;
    }

    private static void applySpeed(Object[] renderers, int index, float speed) throws Exception {
        if (index < 0 || index >= renderers.length) return;
        Object renderer = renderers[index];
        if (renderer == null) return;
        if (!setPlaybackParamsMethod.getDeclaringClass().isInstance(renderer)) return;
        Object params = (Math.abs(speed - 1.0f) < 0.001f && defaultPlaybackParams != null)
                ? defaultPlaybackParams
                : playbackParamsCtor.newInstance(speed, 1.0f);
        setPlaybackParamsMethod.invoke(renderer, params);
    }

    private static double readBpm(Object audioAnalysis, boolean outgoing) {
        try {
            Object bpmObj = audioAnalysis.getClass().getMethod("getBPM").invoke(audioAnalysis);
            if (bpmObj == null) return 0.0;
            Double preferred = (Double) bpmObj.getClass()
                    .getMethod(outgoing ? "getEnding" : "getBeginning")
                    .invoke(bpmObj);
            Double main = (Double) bpmObj.getClass().getMethod("getMain").invoke(bpmObj);
            return AutoMixMath.extractBpm(preferred, main);
        } catch (Throwable ignored) {
            return 0.0;
        }
    }

    private static int[] readBeatsMs(Object audioAnalysis) {
        try {
            Object beatsObj = audioAnalysis.getClass().getMethod("getBeats").invoke(audioAnalysis);
            if (beatsObj == null) return null;
            Integer[] raw = (Integer[]) beatsObj.getClass().getMethod("getBeatsInMilliseconds").invoke(beatsObj);
            if (raw == null || raw.length == 0) {
                raw = (Integer[]) beatsObj.getClass().getMethod("getBarsInMilliseconds").invoke(beatsObj);
            }
            if (raw == null || raw.length == 0) return null;
            int[] out = new int[raw.length];
            int count = 0;
            for (Integer v : raw) {
                if (v != null && v >= 0) out[count++] = v;
            }
            if (count == 0) return null;
            if (count == out.length) return out;
            int[] trimmed = new int[count];
            System.arraycopy(out, 0, trimmed, 0, count);
            return trimmed;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void ensureReflection(Object fadeControl) {
        if (reflectionReady) return;
        synchronized (AutoMixController.class) {
            if (reflectionReady) return;
            try {
                Class<?> ctrl = fadeControl.getClass();
                ClassLoader cl = ctrl.getClassLoader();
                Class<?> mediaItemCls = Class.forName("com.apple.android.music.playback.model.PlayerMediaItem", false, cl);
                getAudioAnalysisMethod = ctrl.getDeclaredMethod("getAudioAnalysis", mediaItemCls);
                getAudioAnalysisMethod.setAccessible(true);

                renderersField = ctrl.getDeclaredField("renderers");
                renderersField.setAccessible(true);
                fadeOutLevelField = ctrl.getDeclaredField("fadeOutLevel");
                fadeOutLevelField.setAccessible(true);
                fadeInLevelField = ctrl.getDeclaredField("fadeInLevel");
                fadeInLevelField.setAccessible(true);
                fadeOutHolderField = ctrl.getDeclaredField("fadeOutPeriodHolder");
                fadeOutHolderField.setAccessible(true);
                fadeInHolderField = ctrl.getDeclaredField("fadeInPeriodHolder");
                fadeInHolderField.setAccessible(true);

                Class<?> holderCls = Class.forName("com.google.android.exoplayer2.MediaPeriodHolder", false, cl);
                getRendererIdxMethod = holderCls.getMethod("getRendererIdx");

                Class<?> paramsCls = Class.forName("com.google.android.exoplayer2.PlaybackParameters", false, cl);
                playbackParamsCtor = paramsCls.getConstructor(float.class, float.class);
                try {
                    defaultPlaybackParams = paramsCls.getField("DEFAULT").get(null);
                } catch (Throwable ignored) {
                    defaultPlaybackParams = playbackParamsCtor.newInstance(1.0f, 1.0f);
                }

                Class<?> audioRendererCls = Class.forName("com.google.android.exoplayer2.audio.MediaCodecAudioRenderer", false, cl);
                setPlaybackParamsMethod = audioRendererCls.getMethod("setPlaybackParameters", paramsCls);
            } catch (Throwable t) {
                Log.w(TAG, "AutoMix reflection setup failed", t);
            } finally {
                reflectionReady = true;
            }
        }
    }
}
