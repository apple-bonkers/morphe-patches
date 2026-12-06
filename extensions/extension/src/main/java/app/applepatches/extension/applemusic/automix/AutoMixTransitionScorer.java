package app.applepatches.extension.applemusic.automix;

import java.util.Locale;

/**
 * Lightweight feature-based transition scorer ("the brain") using Apple Music's
 * server-side AudioAnalysis attributes (BPM, Key, Energy, Melodicness, Loudness).
 */
public final class AutoMixTransitionScorer {
    private AutoMixTransitionScorer() {}

    public static final class Features {
        public final double outBpm;
        public final double inBpm;
        public final double outEnergy;
        public final double inEnergy;
        public final double outMelodicness;
        public final double inMelodicness;
        public final double outLoudnessDb;
        public final double inLoudnessDb;
        public final String outKeyTonic;
        public final String outKeyMode;
        public final String inKeyTonic;
        public final String inKeyMode;

        public Features(
                double outBpm,
                double inBpm,
                double outEnergy,
                double inEnergy,
                double outMelodicness,
                double inMelodicness,
                double outLoudnessDb,
                double inLoudnessDb,
                String outKeyTonic,
                String outKeyMode,
                String inKeyTonic,
                String inKeyMode) {
            this.outBpm = outBpm;
            this.inBpm = inBpm;
            this.outEnergy = outEnergy;
            this.inEnergy = inEnergy;
            this.outMelodicness = outMelodicness;
            this.inMelodicness = inMelodicness;
            this.outLoudnessDb = outLoudnessDb;
            this.inLoudnessDb = inLoudnessDb;
            this.outKeyTonic = outKeyTonic == null ? "" : outKeyTonic;
            this.outKeyMode = outKeyMode == null ? "" : outKeyMode;
            this.inKeyTonic = inKeyTonic == null ? "" : inKeyTonic;
            this.inKeyMode = inKeyMode == null ? "" : inKeyMode;
        }
    }

    public static final class TransitionProfile {
        public final float compatibilityScore;
        public final float progressAcceleration;
        public final boolean preferBarAlignment;

        public TransitionProfile(
                float compatibilityScore,
                float progressAcceleration,
                boolean preferBarAlignment) {
            this.compatibilityScore = compatibilityScore;
            this.progressAcceleration = progressAcceleration;
            this.preferBarAlignment = preferBarAlignment;
        }
    }

    public static TransitionProfile score(
            Features f,
            AutoMixMath.TempoPlan plan,
            boolean protectVocals) {
        if (f == null || plan == null || !plan.active) {
            return new TransitionProfile(0.0f, 1.0f, false);
        }

        // 1. Tempo closeness score [0..1]
        double ratio = plan.outBpm > 0 && plan.effectiveInBpm > 0
                ? Math.max(plan.outBpm / plan.effectiveInBpm, plan.effectiveInBpm / plan.outBpm)
                : 1.5;
        float tempoScore = clamp01((float) (1.0 - (ratio - 1.0) / 0.25));

        // 2. Harmonic Camelot key compatibility [0..1]
        float keyScore = harmonicCompatibility(f.outKeyTonic, f.outKeyMode, f.inKeyTonic, f.inKeyMode);

        // 3. Energy & loudness continuity [0..1]
        float energyDelta = (float) Math.abs(f.outEnergy - f.inEnergy);
        float energyScore = clamp01(1.0f - energyDelta);
        float loudDelta = (float) Math.abs(f.outLoudnessDb - f.inLoudnessDb);
        float loudScore = clamp01(1.0f - loudDelta / 12.0f);

        // Weighted linear model
        float compatibility = clamp01(
                0.45f * tempoScore
                + 0.25f * keyScore
                + 0.20f * energyScore
                + 0.10f * loudScore
        );

        // 4. Vocal clash protection: shorten overlap when both tracks are melodic/vocal-heavy
        float vocalOverlap = (float) Math.min(f.outMelodicness, f.inMelodicness);
        float accel = 1.0f;
        if (protectVocals && vocalOverlap >= 0.65f) {
            accel = 1.25f + 0.25f * clamp01((vocalOverlap - 0.65f) / 0.35f);
        } else if (compatibility >= 0.78f && vocalOverlap < 0.5f) {
            // Smooth instrumental/harmonic match can breathe slightly longer
            accel = 0.90f;
        }

        // Prefer 4-beat bar alignment when tracks are rhythmically compatible
        boolean preferBars = compatibility >= 0.55f;
        return new TransitionProfile(compatibility, accel, preferBars);
    }

    static float harmonicCompatibility(String t1, String m1, String t2, String m2) {
        int c1 = camelotNumber(t1, m1);
        int c2 = camelotNumber(t2, m2);
        if (c1 < 0 || c2 < 0) return 0.5f;
        boolean min1 = isMinor(m1);
        boolean min2 = isMinor(m2);
        int diff = Math.abs(c1 - c2);
        diff = Math.min(diff, 12 - diff);
        if (diff == 0 && min1 == min2) return 1.0f;     // Same key
        if (diff == 0 && min1 != min2) return 0.90f;    // Relative major/minor
        if (diff == 1 && min1 == min2) return 0.85f;    // Adjacent fifth/fourth
        if (diff == 2 && min1 == min2) return 0.65f;
        return Math.max(0.15f, 1.0f - diff * 0.16f);
    }

    private static boolean isMinor(String mode) {
        return mode != null && mode.toLowerCase(Locale.ROOT).contains("min");
    }

    private static int camelotNumber(String tonic, String mode) {
        int pc = pitchClass(tonic);
        if (pc < 0) return -1;
        // Standard circle-of-fifths mapping for major; relative major (+3 semitones) for minor.
        int effectiveMajorPc = isMinor(mode) ? (pc + 3) % 12 : pc;
        // C(0)->8, G(7)->9, D(2)->10, A(9)->11, E(4)->12, B(11)->1, F#(6)->2, Db(1)->3, Ab(8)->4, Eb(3)->5, Bb(10)->6, F(5)->7
        return ((effectiveMajorPc * 7 + 8 - 1) % 12) + 1;
    }

    private static int pitchClass(String tonic) {
        if (tonic == null) return -1;
        String s = tonic.trim().toLowerCase(Locale.ROOT)
                .replace("♯", "#")
                .replace("♭", "b");
        switch (s) {
            case "c":
            case "b#":
                return 0;
            case "c#":
            case "db":
                return 1;
            case "d":
                return 2;
            case "d#":
            case "eb":
                return 3;
            case "e":
            case "fb":
                return 4;
            case "f":
            case "e#":
                return 5;
            case "f#":
            case "gb":
                return 6;
            case "g":
                return 7;
            case "g#":
            case "ab":
                return 8;
            case "a":
                return 9;
            case "a#":
            case "bb":
                return 10;
            case "b":
            case "cb":
                return 11;
            default:
                return -1;
        }
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }
}
