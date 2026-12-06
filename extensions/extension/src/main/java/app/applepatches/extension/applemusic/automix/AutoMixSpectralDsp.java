package app.applepatches.extension.applemusic.automix;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Real-time 3-band crossover (bass swap) + mid-side center-vocal ducking DSP
 * for stereo PCM16 (encoding=2) and PCM_FLOAT (encoding=4) ExoPlayer buffers.
 */
public final class AutoMixSpectralDsp {
    public static final int ROLE_NONE = 0;
    public static final int ROLE_OUTGOING = 1;
    public static final int ROLE_INCOMING = 2;

    public static final int ENCODING_PCM_16BIT = 2;
    public static final int ENCODING_PCM_FLOAT = 4;

    private static final double LOW_CUTOFF_HZ = 250.0;
    private static final double HIGH_CUTOFF_HZ = 3200.0;

    public static final class MixState {
        public volatile int role = ROLE_NONE;
        public volatile float progress = 0.0f;
        public volatile float separation = 0.70f;
        public volatile int fadeCurve = 0;
    }

    public static final class ProcessorState {
        private int configuredSampleRate = -1;
        // 2nd-order Butterworth coefficients for low-pass (250 Hz) and high-pass (3200 Hz)
        private float lpB0, lpB1, lpB2, lpA1, lpA2;
        private float hpB0, hpB1, hpB2, hpA1, hpA2;

        // Per-channel filter histories (L=0, R=1)
        private final float[] lpX1 = new float[2];
        private final float[] lpX2 = new float[2];
        private final float[] lpY1 = new float[2];
        private final float[] lpY2 = new float[2];

        private final float[] hpX1 = new float[2];
        private final float[] hpX2 = new float[2];
        private final float[] hpY1 = new float[2];
        private final float[] hpY2 = new float[2];

        public void resetFilters() {
            for (int ch = 0; ch < 2; ch++) {
                lpX1[ch] = lpX2[ch] = lpY1[ch] = lpY2[ch] = 0.0f;
                hpX1[ch] = hpX2[ch] = hpY1[ch] = hpY2[ch] = 0.0f;
            }
        }

        void ensureCoefficients(int sampleRate) {
            if (sampleRate <= 0 || sampleRate == configuredSampleRate) return;
            configuredSampleRate = sampleRate;
            resetFilters();

            double sr = sampleRate;
            // Low-pass @ 250 Hz, Q = 1/sqrt(2)
            double w0Lp = 2.0 * Math.PI * Math.min(LOW_CUTOFF_HZ, sr * 0.4) / sr;
            double cosLp = Math.cos(w0Lp);
            double alphaLp = Math.sin(w0Lp) / Math.sqrt(2.0);
            double a0Lp = 1.0 + alphaLp;
            lpB0 = (float) (((1.0 - cosLp) * 0.5) / a0Lp);
            lpB1 = (float) ((1.0 - cosLp) / a0Lp);
            lpB2 = lpB0;
            lpA1 = (float) ((-2.0 * cosLp) / a0Lp);
            lpA2 = (float) ((1.0 - alphaLp) / a0Lp);

            // High-pass @ 3200 Hz, Q = 1/sqrt(2)
            double w0Hp = 2.0 * Math.PI * Math.min(HIGH_CUTOFF_HZ, sr * 0.45) / sr;
            double cosHp = Math.cos(w0Hp);
            double alphaHp = Math.sin(w0Hp) / Math.sqrt(2.0);
            double a0Hp = 1.0 + alphaHp;
            hpB0 = (float) (((1.0 + cosHp) * 0.5) / a0Hp);
            hpB1 = (float) (-(1.0 + cosHp) / a0Hp);
            hpB2 = hpB0;
            hpA1 = (float) ((-2.0 * cosHp) / a0Hp);
            hpA2 = (float) ((1.0 - alphaHp) / a0Hp);
        }
    }

    private static final Map<Object, MixState> RENDERER_MIX_STATES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Object> PROCESSOR_TO_RENDERER =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, ProcessorState> PROCESSOR_STATES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private AutoMixSpectralDsp() {}

    public static void bindProcessorToRenderer(Object processor, Object renderer) {
        if (processor != null && renderer != null) {
            PROCESSOR_TO_RENDERER.put(processor, renderer);
        }
    }

    public static Object getRendererForProcessor(Object processor) {
        return processor != null ? PROCESSOR_TO_RENDERER.get(processor) : null;
    }

    public static void setRendererMixState(
            Object renderer,
            int role,
            float progress,
            float separation,
            int fadeCurve) {
        if (renderer == null) return;
        if (role == ROLE_NONE) {
            RENDERER_MIX_STATES.remove(renderer);
            return;
        }
        MixState state = RENDERER_MIX_STATES.get(renderer);
        if (state == null) {
            state = new MixState();
            RENDERER_MIX_STATES.put(renderer, state);
        }
        state.role = role;
        state.progress = Math.max(0.0f, Math.min(1.0f, progress));
        state.separation = Math.max(0.0f, Math.min(1.0f, separation));
        state.fadeCurve = fadeCurve;
    }

    public static void clearRendererMixState(Object renderer) {
        if (renderer != null) {
            RENDERER_MIX_STATES.remove(renderer);
        }
    }

    public static boolean isSupportedFormat(int sampleRate, int channelCount, int encoding) {
        return sampleRate > 0
                && channelCount == 2
                && (encoding == ENCODING_PCM_16BIT || encoding == ENCODING_PCM_FLOAT);
    }

    public static void onFlush(Object processor) {
        ProcessorState ps = PROCESSOR_STATES.get(processor);
        if (ps != null) ps.resetFilters();
    }

    public static void onReset(Object processor) {
        PROCESSOR_STATES.remove(processor);
    }

    /**
     * Processes input PCM if the owning renderer is currently in an active AutoMix crossfade.
     * Returns null for zero-copy passthrough when idle or disabled.
     */
    public static ByteBuffer processInput(
            Object processor,
            ByteBuffer input,
            int sampleRate,
            int channelCount,
            int encoding) {
        if (processor == null || input == null || !input.hasRemaining()) return null;
        if (!isSupportedFormat(sampleRate, channelCount, encoding)) return null;

        Object renderer = PROCESSOR_TO_RENDERER.get(processor);
        if (renderer == null) return null;
        MixState mix = RENDERER_MIX_STATES.get(renderer);
        if (mix == null || mix.role == ROLE_NONE || mix.separation <= 0.01f) {
            return null;
        }

        ProcessorState ps = PROCESSOR_STATES.get(processor);
        if (ps == null) {
            ps = new ProcessorState();
            PROCESSOR_STATES.put(processor, ps);
        }

        ByteBuffer out = ByteBuffer.allocateDirect(input.remaining()).order(ByteOrder.LITTLE_ENDIAN);
        int startPos = input.position();
        out.put(input);
        out.flip();
        input.position(startPos);

        processBufferInPlace(out, ps, sampleRate, encoding, mix.role, mix.progress, mix.separation, mix.fadeCurve);
        out.position(0);
        return out;
    }

    /**
     * Core in-place DSP routine (directly unit-tested on JVM).
     */
    public static void processBufferInPlace(
            ByteBuffer buffer,
            ProcessorState ps,
            int sampleRate,
            int encoding,
            int role,
            float rawProgress,
            float separation,
            int fadeCurve) {
        if (buffer == null || ps == null || role == ROLE_NONE || separation <= 0.01f) return;
        ps.ensureCoefficients(sampleRate);

        float p = AutoMixMath.shapedProgress(rawProgress, fadeCurve);
        float sep = Math.max(0.0f, Math.min(1.0f, separation));

        // Compute band gains for outgoing vs incoming bass swap + center-vocal ducking
        float lowGain;
        float midSideCenterGain;
        float highGain;

        if (role == ROLE_OUTGOING) {
            // Outgoing drops bass early (by progress 0.60) and ducks center vocals smoothly
            float bassFade = Math.min(1.0f, p / 0.60f);
            lowGain = 1.0f - sep * 0.90f * bassFade;
            midSideCenterGain = 1.0f - sep * 0.65f * p;
            highGain = 1.0f - sep * 0.20f * p;
        } else {
            // Incoming holds bass back until midpoint (0.42 -> 0.85), while mids/highs enter cleanly
            float bassEnter = p <= 0.42f ? 0.0f : Math.min(1.0f, (p - 0.42f) / 0.43f);
            lowGain = (1.0f - sep * 0.85f) + sep * 0.85f * bassEnter;
            float earlyDuck = 1.0f - p;
            midSideCenterGain = 1.0f - sep * 0.35f * earlyDuck;
            highGain = 1.0f;
        }

        ByteBuffer buf = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int pos = buf.position();
        int limit = buf.limit();

        if (encoding == ENCODING_PCM_16BIT) {
            for (int i = pos; i + 3 < limit; i += 4) {
                float inL = buf.getShort(i) / 32768.0f;
                float inR = buf.getShort(i + 2) / 32768.0f;

                float lowL = biquadLp(ps, 0, inL);
                float lowR = biquadLp(ps, 1, inR);
                float highL = biquadHp(ps, 0, inL);
                float highR = biquadHp(ps, 1, inR);
                float midBandL = inL - lowL - highL;
                float midBandR = inR - lowR - highR;

                // Mid-side decomposition of the vocal/mid band
                float midCenter = 0.5f * (midBandL + midBandR) * midSideCenterGain;
                float midSide = 0.5f * (midBandL - midBandR);

                float outL = lowL * lowGain + (midCenter + midSide) + highL * highGain;
                float outR = lowR * lowGain + (midCenter - midSide) + highR * highGain;

                buf.putShort(i, floatToPcm16(outL));
                buf.putShort(i + 2, floatToPcm16(outR));
            }
        } else if (encoding == ENCODING_PCM_FLOAT) {
            for (int i = pos; i + 7 < limit; i += 8) {
                float inL = buf.getFloat(i);
                float inR = buf.getFloat(i + 4);

                float lowL = biquadLp(ps, 0, inL);
                float lowR = biquadLp(ps, 1, inR);
                float highL = biquadHp(ps, 0, inL);
                float highR = biquadHp(ps, 1, inR);
                float midBandL = inL - lowL - highL;
                float midBandR = inR - lowR - highR;

                float midCenter = 0.5f * (midBandL + midBandR) * midSideCenterGain;
                float midSide = 0.5f * (midBandL - midBandR);

                float outL = clampFloat(lowL * lowGain + (midCenter + midSide) + highL * highGain);
                float outR = clampFloat(lowR * lowGain + (midCenter - midSide) + highR * highGain);

                buf.putFloat(i, outL);
                buf.putFloat(i + 4, outR);
            }
        }
    }

    private static float biquadLp(ProcessorState ps, int ch, float x) {
        float y = ps.lpB0 * x + ps.lpB1 * ps.lpX1[ch] + ps.lpB2 * ps.lpX2[ch]
                - ps.lpA1 * ps.lpY1[ch] - ps.lpA2 * ps.lpY2[ch];
        ps.lpX2[ch] = ps.lpX1[ch];
        ps.lpX1[ch] = x;
        ps.lpY2[ch] = ps.lpY1[ch];
        ps.lpY1[ch] = y;
        return y;
    }

    private static float biquadHp(ProcessorState ps, int ch, float x) {
        float y = ps.hpB0 * x + ps.hpB1 * ps.hpX1[ch] + ps.hpB2 * ps.hpX2[ch]
                - ps.hpA1 * ps.hpY1[ch] - ps.hpA2 * ps.hpY2[ch];
        ps.hpX2[ch] = ps.hpX1[ch];
        ps.hpX1[ch] = x;
        ps.hpY2[ch] = ps.hpY1[ch];
        ps.hpY1[ch] = y;
        return y;
    }

    private static short floatToPcm16(float sample) {
        int scaled = Math.round(clampFloat(sample) * 32767.0f);
        if (scaled > 32767) return 32767;
        if (scaled < -32768) return -32768;
        return (short) scaled;
    }

    private static float clampFloat(float v) {
        if (!Float.isFinite(v)) return 0.0f;
        return Math.max(-1.0f, Math.min(1.0f, v));
    }
}
