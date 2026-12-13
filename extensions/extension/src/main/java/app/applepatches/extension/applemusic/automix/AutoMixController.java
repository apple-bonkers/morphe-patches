package app.applepatches.extension.applemusic.automix;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

public final class AutoMixController {
    private static final String TAG = "AppleMusicAutoMix";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long SHORT_TRACK_MS = 60_000L;

    private static final class TransitionState {
        AutoMixMath.TempoPlan plan = AutoMixMath.TempoPlan.NONE;
        AutoMixTransitionScorer.TransitionProfile profile =
                new AutoMixTransitionScorer.TransitionProfile(0f, 1f, false);
        int[] outBeatsMs;
        int[] outBarsMs;
        long speedSettleMs = 5000L;
        long deferStartSinceMs = 0L;
        long lastParamUpdateMs = 0L;
        float lastOutSpeed = 1.0f;
        float lastInSpeed = 1.0f;
        boolean modifiedRenderers = false;
        boolean loggedTick = false;
        Object lastOutRenderer;
        Object lastInRenderer;
    }

    private static volatile Context appContext;
    private static volatile WeakReference<Object> activeFadeControl = new WeakReference<>(null);
    private static final Map<Object, TransitionState> STATES =
            Collections.synchronizedMap(new WeakHashMap<>());

    // Cached reflection handles
    private static volatile boolean reflectionReady;
    private static Method getAudioAnalysisMethod;
    private static Field crossFadeStateField;
    private static Field crossFadeDurationField;
    private static Method setCrossFadeStateMethod;
    private static Method setCrossFadeDurationMethod;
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
            AutoMixPrefs.syncAppleCrossfadePrefs(appContext);
        }
    }

    static void syncActiveFadeControl(Context ctx) {
        Object fadeControl = activeFadeControl.get();
        if (fadeControl != null && ctx != null) {
            applyFadeControlSettings(fadeControl, ctx);
        }
    }

    private static void applyFadeControlSettings(Object fadeControl, Context ctx) {
        if (fadeControl == null || ctx == null) return;
        try {
            ensureReflection(fadeControl);
            int desiredState = AutoMixPrefs.getAppleCrossfadeState(ctx);
            int desiredDuration = AutoMixPrefs.getCrossfadeDurationSec(ctx);
            if (crossFadeDurationField != null && setCrossFadeDurationMethod != null) {
                int currentDur = crossFadeDurationField.getInt(fadeControl);
                if (currentDur != desiredDuration) {
                    setCrossFadeDurationMethod.invoke(fadeControl, desiredDuration);
                }
            }
            if (crossFadeStateField != null && setCrossFadeStateMethod != null) {
                int currentState = crossFadeStateField.getInt(fadeControl);
                if (currentState != desiredState) {
                    setCrossFadeStateMethod.invoke(fadeControl, desiredState);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed syncing PlayerAudioFadeControl state", t);
        }
    }

    /**
     * Hooked at the start of PlayerAudioFadeControl.setComposerTransition(outItem, inItem).
     * Reads Apple Music's server-side AudioAnalysis (BPM, beat/bar grids, energy, melodicness, loudness, key).
     */
    public static void onTransitionPrepared(Object fadeControl, Object outItem, Object inItem) {
        Context ctx = appContext;
        if (fadeControl == null || outItem == null || inItem == null) return;
        activeFadeControl = new WeakReference<>(fadeControl);
        if (ctx != null) {
            applyFadeControlSettings(fadeControl, ctx);
        }
        if (ctx != null && !AutoMixPrefs.isEnabled(ctx)) {
            STATES.remove(fadeControl);
            return;
        }
        try {
            if (ctx != null && AutoMixPrefs.isDisableAutoMixSameAlbum(ctx) && isSameAlbum(outItem, inItem)) {
                STATES.remove(fadeControl);
                return;
            }
            if (ctx != null && AutoMixPrefs.isDisableAutoMixShortTracks(ctx)
                    && (isShortTrack(outItem) || isShortTrack(inItem))) {
                STATES.remove(fadeControl);
                return;
            }

            ensureReflection(fadeControl);
            if (getAudioAnalysisMethod == null) return;

            Object outAnalysis = getAudioAnalysisMethod.invoke(fadeControl, outItem);
            Object inAnalysis = getAudioAnalysisMethod.invoke(fadeControl, inItem);
            if (outAnalysis == null || inAnalysis == null) {
                TransitionState fallbackState = new TransitionState();
                fallbackState.speedSettleMs = ctx != null ? AutoMixPrefs.getSpeedSettleMs(ctx) : 5000L;
                STATES.put(fadeControl, fallbackState);
                Log.d(TAG, "AutoMix fallback DSP ready (AudioAnalysis unavailable)");
                return;
            }

            double outBpm = readBpm(outAnalysis, true);
            double inBpm = readBpm(inAnalysis, false);
            boolean beatMatchOn = ctx == null || AutoMixPrefs.isBeatMatchingEnabled(ctx);
            double maxStretch = ctx != null ? AutoMixPrefs.getMaxStretchRatio(ctx) : AutoMixMath.DEFAULT_MAX_STRETCH;
            boolean skipLargeGap = ctx == null || AutoMixPrefs.isDisableAutoMixLargeBpm(ctx);
            if (!skipLargeGap) {
                maxStretch = Math.max(maxStretch, 1.30);
            }
            AutoMixMath.TempoPlan plan = beatMatchOn
                    ? AutoMixMath.computeTempoPlan(outBpm, inBpm, maxStretch)
                    : AutoMixMath.TempoPlan.NONE;

            String[] outKey = readKey(outAnalysis, true);
            String[] inKey = readKey(inAnalysis, false);
            AutoMixTransitionScorer.Features features = new AutoMixTransitionScorer.Features(
                    outBpm,
                    inBpm,
                    readMainMetric(outAnalysis, "getEnergy"),
                    readMainMetric(inAnalysis, "getEnergy"),
                    readMainMetric(outAnalysis, "getMelodicness"),
                    readMainMetric(inAnalysis, "getMelodicness"),
                    readLoudnessDb(outAnalysis, true),
                    readLoudnessDb(inAnalysis, false),
                    outKey[0], outKey[1],
                    inKey[0], inKey[1]
            );
            boolean protectVocals = ctx != null && AutoMixPrefs.isProtectVocalsEnabled(ctx);
            AutoMixTransitionScorer.TransitionProfile profile =
                    AutoMixTransitionScorer.score(features, plan, protectVocals);

            TransitionState state = new TransitionState();
            state.plan = plan;
            state.profile = profile;
            state.outBeatsMs = readBeatGrid(outAnalysis, "getBeatsInMilliseconds");
            state.outBarsMs = readBeatGrid(outAnalysis, "getBarsInMilliseconds");
            state.speedSettleMs = ctx != null ? AutoMixPrefs.getSpeedSettleMs(ctx) : 5000L;
            STATES.put(fadeControl, state);

            if (plan.active) {
                Log.d(TAG, String.format(
                        "AutoMix plan ready: %.1f->%.1f BPM (eff=%.1f, compat=%.2f, accel=%.2f, bars=%s)",
                        outBpm, inBpm, plan.effectiveInBpm, profile.compatibilityScore,
                        profile.progressAcceleration, profile.preferBarAlignment));
            }
        } catch (Throwable t) {
            Log.w(TAG, "AutoMix transition preparation failed", t);
        }
    }

    /**
     * Hooked at the start of PlayerAudioFadeControl.maybeStartCrossFading(outHolder, inHolder, positionUs).
     * Returns true to defer crossfade start briefly until the next outgoing bar downbeat or beat lands.
     */
    public static boolean shouldDeferStartForBeat(
            Object fadeControl, Object outHolder, Object inHolder, long positionUs) {
        Context ctx = appContext;
        if (fadeControl != null) {
            activeFadeControl = new WeakReference<>(fadeControl);
            if (ctx != null) {
                applyFadeControlSettings(fadeControl, ctx);
            }
        }
        if (fadeControl == null || ctx == null
                || !AutoMixPrefs.isEnabled(ctx)
                || !AutoMixPrefs.isBeatMatchingEnabled(ctx)
                || !AutoMixPrefs.isBeatAlignEnabled(ctx)) {
            return false;
        }
        TransitionState state = STATES.get(fadeControl);
        if (state == null || !state.plan.active) {
            return false;
        }
        if ((state.outBeatsMs == null || state.outBeatsMs.length == 0)
                && (state.outBarsMs == null || state.outBarsMs.length == 0)) {
            return false;
        }
        long nowMs = SystemClock.elapsedRealtime();
        if (state.deferStartSinceMs == 0L) {
            state.deferStartSinceMs = nowMs;
        } else if (nowMs - state.deferStartSinceMs >= (state.profile.preferBarAlignment ? 900L : AutoMixMath.MAX_BEAT_ALIGN_DELAY_MS)) {
            return false;
        }
        long posMs = positionUs / 1000L;
        long delayMs = AutoMixMath.barOrBeatAlignDelayMs(
                posMs, state.outBarsMs, state.outBeatsMs, state.plan.outBpm, state.profile.preferBarAlignment);
        return delayMs > 0L;
    }

    /**
     * Hooked into PlayerAudioFadeControl.doCrossFade(outHolder, inHolder, positionUs).
     * Drives real-time spectral separation DSP and beat-locked tempo ramping across both renderers.
     */
    public static void onCrossFadeTick(
            Object fadeControl, Object outHolder, Object inHolder, long positionUs) {
        Context ctx = appContext;
        if (fadeControl == null || outHolder == null || inHolder == null) return;
        if (ctx != null && !AutoMixPrefs.isEnabled(ctx)) return;
        TransitionState state = STATES.get(fadeControl);
        if (state == null) return;

        try {
            ensureReflection(fadeControl);
            if (renderersField == null || getRendererIdxMethod == null) return;
            Object[] renderers = (Object[]) renderersField.get(fadeControl);
            if (renderers == null) return;

            int outIdx = (Integer) getRendererIdxMethod.invoke(outHolder);
            int inIdx = (Integer) getRendererIdxMethod.invoke(inHolder);
            Object outRenderer = (outIdx >= 0 && outIdx < renderers.length) ? renderers[outIdx] : null;
            Object inRenderer = (inIdx >= 0 && inIdx < renderers.length) ? renderers[inIdx] : null;

            float inLvl = fadeInLevelField != null ? fadeInLevelField.getFloat(fadeControl) : 0f;
            float outLvl = fadeOutLevelField != null ? fadeOutLevelField.getFloat(fadeControl) : 1f;
            float rawProgress = computeProgress(inLvl, outLvl);
            float progress = Math.min(1.0f, rawProgress * state.profile.progressAcceleration);

            // 1. Update real-time DSP spectral separation & vocal ducking on both renderers
            float separation = ctx != null ? (AutoMixPrefs.getSpectralSeparation(ctx) / 100.0f) : 0.70f;
            int fadeCurve = ctx != null ? AutoMixPrefs.getFadeCurve(ctx) : AutoMixPrefs.CURVE_EQUAL_POWER;
            if (outRenderer != null) {
                state.lastOutRenderer = outRenderer;
                AutoMixSpectralDsp.setRendererMixState(
                        outRenderer, AutoMixSpectralDsp.ROLE_OUTGOING, progress, separation, fadeCurve);
            }
            if (inRenderer != null) {
                state.lastInRenderer = inRenderer;
                AutoMixSpectralDsp.setRendererMixState(
                        inRenderer, AutoMixSpectralDsp.ROLE_INCOMING, progress, separation, fadeCurve);
            }
            if (!state.loggedTick) {
                state.loggedTick = true;
                Log.d(TAG, String.format(
                        "AutoMix tick active: raw=%.2f accel=%.2f out=%s in=%s",
                        rawProgress, progress,
                        outRenderer != null ? outRenderer.getClass().getSimpleName() : "null",
                        inRenderer != null ? inRenderer.getClass().getSimpleName() : "null"));
            }

            // 2. Update beat-locked tempo ramping when a TempoPlan is active
            if (!state.plan.active || setPlaybackParamsMethod == null) return;
            AutoMixMath.SpeedPair speeds = progress >= 0.99f
                    ? AutoMixMath.SpeedPair.UNITY
                    : AutoMixMath.speedsAtProgress(state.plan, progress);

            long nowMs = SystemClock.elapsedRealtime();
            boolean changedEnough = Math.abs(speeds.outSpeed - state.lastOutSpeed) >= 0.004f
                    || Math.abs(speeds.inSpeed - state.lastInSpeed) >= 0.004f;
            if (state.modifiedRenderers && !changedEnough && (nowMs - state.lastParamUpdateMs) < 50L) {
                return;
            }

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
     * Clears DSP spectral mix state and smoothly settles renderer playback speed back to 1.0x.
     */
    public static void onReset(Object fadeControl) {
        if (fadeControl == null) return;
        TransitionState state = STATES.remove(fadeControl);
        if (state == null) return;

        if (state.lastOutRenderer != null) AutoMixSpectralDsp.clearRendererMixState(state.lastOutRenderer);
        if (state.lastInRenderer != null) AutoMixSpectralDsp.clearRendererMixState(state.lastInRenderer);

        try {
            ensureReflection(fadeControl);
            if (renderersField == null || getRendererIdxMethod == null) return;
            Object[] renderers = (Object[]) renderersField.get(fadeControl);
            if (renderers == null) return;

            Object outHolder = fadeOutHolderField != null ? fadeOutHolderField.get(fadeControl) : null;
            Object inHolder = fadeInHolderField != null ? fadeInHolderField.get(fadeControl) : null;

            Object outRenderer = null;
            if (outHolder != null) {
                int idx = (Integer) getRendererIdxMethod.invoke(outHolder);
                if (idx >= 0 && idx < renderers.length) outRenderer = renderers[idx];
            }
            Object inRenderer = null;
            if (inHolder != null) {
                int idx = (Integer) getRendererIdxMethod.invoke(inHolder);
                if (idx >= 0 && idx < renderers.length) inRenderer = renderers[idx];
            }

            AutoMixSpectralDsp.clearRendererMixState(outRenderer);
            AutoMixSpectralDsp.clearRendererMixState(inRenderer);

            if (!state.modifiedRenderers || setPlaybackParamsMethod == null) return;
            if (outRenderer != null) {
                applySpeedDirect(outRenderer, 1.0f);
            }
            if (inRenderer != null) {
                if (state.speedSettleMs > 100L && Math.abs(state.lastInSpeed - 1.0f) >= 0.004f) {
                    scheduleSettleRamp(inRenderer, state.lastInSpeed, state.speedSettleMs);
                } else {
                    applySpeedDirect(inRenderer, 1.0f);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "AutoMix reset failed", t);
        }
    }

    private static void scheduleSettleRamp(Object renderer, float startSpeed, long settleMs) {
        final WeakReference<Object> ref = new WeakReference<>(renderer);
        final long startMs = SystemClock.elapsedRealtime();
        final Runnable step = new Runnable() {
            @Override
            public void run() {
                Object r = ref.get();
                if (r == null) return;
                long elapsed = SystemClock.elapsedRealtime() - startMs;
                float t = Math.min(1.0f, Math.max(0.0f, (float) elapsed / (float) settleMs));
                float smooth = t * t * (3.0f - 2.0f * t);
                float speed = startSpeed + (1.0f - startSpeed) * smooth;
                try {
                    if (t >= 1.0f) {
                        setPlaybackParamsMethod.invoke(r, defaultPlaybackParams);
                    } else {
                        setPlaybackParamsMethod.invoke(r, playbackParamsCtor.newInstance(speed, 1.0f));
                        MAIN.postDelayed(this, 60L);
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        MAIN.postDelayed(step, 60L);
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
        applySpeedDirect(renderers[index], speed);
    }

    private static void applySpeedDirect(Object renderer, float speed) throws Exception {
        if (renderer == null || !setPlaybackParamsMethod.getDeclaringClass().isInstance(renderer)) return;
        Object params = (Math.abs(speed - 1.0f) < 0.001f && defaultPlaybackParams != null)
                ? defaultPlaybackParams
                : playbackParamsCtor.newInstance(speed, 1.0f);
        setPlaybackParamsMethod.invoke(renderer, params);
    }

    private static boolean isSameAlbum(Object outItem, Object inItem) {
        String a1 = readStringGetter(outItem, "getAlbumTitle");
        String a2 = readStringGetter(inItem, "getAlbumTitle");
        if (!a1.isEmpty() && a1.equalsIgnoreCase(a2)) return true;
        String id1 = readStringGetter(outItem, "getAlbumId");
        String id2 = readStringGetter(inItem, "getAlbumId");
        return !id1.isEmpty() && id1.equals(id2);
    }

    private static boolean isShortTrack(Object item) {
        try {
            long dur = (Long) item.getClass().getMethod("getDuration").invoke(item);
            return dur > 0L && dur < SHORT_TRACK_MS;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static double readMainMetric(Object audioAnalysis, String getter) {
        try {
            Object obj = audioAnalysis.getClass().getMethod(getter).invoke(audioAnalysis);
            if (obj == null) return 0.0;
            Double val = (Double) obj.getClass().getMethod("getMain").invoke(obj);
            return val != null && Double.isFinite(val) ? val : 0.0;
        } catch (Throwable ignored) {
            return 0.0;
        }
    }

    private static double readLoudnessDb(Object audioAnalysis, boolean outgoing) {
        try {
            Object obj = audioAnalysis.getClass().getMethod("getLoudness").invoke(audioAnalysis);
            if (obj == null) return -14.0;
            Object base = obj.getClass().getMethod(outgoing ? "getEnding" : "getBeginning").invoke(obj);
            if (base == null) base = obj.getClass().getMethod("getMain").invoke(obj);
            if (base == null) return -14.0;
            Double val = (Double) base.getClass().getMethod("getValue").invoke(base);
            return val != null && Double.isFinite(val) ? val : -14.0;
        } catch (Throwable ignored) {
            return -14.0;
        }
    }

    private static String[] readKey(Object audioAnalysis, boolean outgoing) {
        String[] res = new String[]{"", ""};
        try {
            Object obj = audioAnalysis.getClass().getMethod("getKey").invoke(audioAnalysis);
            if (obj == null) return res;
            Object base = obj.getClass().getMethod(outgoing ? "getEnding" : "getBeginning").invoke(obj);
            if (base == null) base = obj.getClass().getMethod("getMain").invoke(obj);
            if (base == null) return res;
            Object tonic = base.getClass().getMethod("getTonic").invoke(base);
            Object mode = base.getClass().getMethod("getMode").invoke(base);
            if (tonic != null) res[0] = tonic.toString();
            if (mode != null) res[1] = mode.toString();
        } catch (Throwable ignored) {
        }
        return res;
    }

    private static String readStringGetter(Object target, String getter) {
        try {
            Object v = target.getClass().getMethod(getter).invoke(target);
            return v != null ? v.toString().trim() : "";
        } catch (Throwable ignored) {
            return "";
        }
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

    private static int[] readBeatGrid(Object audioAnalysis, String getter) {
        try {
            Object beatsObj = audioAnalysis.getClass().getMethod("getBeats").invoke(audioAnalysis);
            if (beatsObj == null) return null;
            Integer[] raw = (Integer[]) beatsObj.getClass().getMethod(getter).invoke(beatsObj);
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

                crossFadeStateField = ctrl.getDeclaredField("crossFadeState");
                crossFadeStateField.setAccessible(true);
                crossFadeDurationField = ctrl.getDeclaredField("crossFadeDuration");
                crossFadeDurationField.setAccessible(true);
                setCrossFadeStateMethod = ctrl.getDeclaredMethod("setCrossFadeState", int.class);
                setCrossFadeDurationMethod = ctrl.getDeclaredMethod("setCrossFadeDuration", int.class);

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

                Class<?> mediaClockCls = Class.forName("com.google.android.exoplayer2.util.MediaClock", false, cl);
                setPlaybackParamsMethod = mediaClockCls.getMethod("setPlaybackParameters", paramsCls);
            } catch (Throwable t) {
                Log.w(TAG, "AutoMix reflection setup failed", t);
            } finally {
                reflectionReady = true;
            }
        }
    }
}
