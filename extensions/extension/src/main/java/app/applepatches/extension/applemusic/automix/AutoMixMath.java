package app.applepatches.extension.applemusic.automix;

/**
 * Pure-Java BPM tempo-matching and beat-phase alignment calculations for AutoMix.
 */
public final class AutoMixMath {
    public static final double MIN_VALID_BPM = 40.0;
    public static final double MAX_VALID_BPM = 240.0;
    public static final double DEFAULT_MAX_STRETCH = 1.15;
    public static final long MAX_BEAT_ALIGN_DELAY_MS = 650L;

    private AutoMixMath() {}

    public static final class TempoPlan {
        public static final TempoPlan NONE = new TempoPlan(false, 0.0, 0.0, 1.0f);

        public final boolean active;
        public final double outBpm;
        public final double effectiveInBpm;
        public final float initialInSpeed;

        TempoPlan(boolean active, double outBpm, double effectiveInBpm, float initialInSpeed) {
            this.active = active;
            this.outBpm = outBpm;
            this.effectiveInBpm = effectiveInBpm;
            this.initialInSpeed = initialInSpeed;
        }
    }

    public static final class SpeedPair {
        public static final SpeedPair UNITY = new SpeedPair(1.0f, 1.0f);

        public final float outSpeed;
        public final float inSpeed;

        public SpeedPair(float outSpeed, float inSpeed) {
            this.outSpeed = outSpeed;
            this.inSpeed = inSpeed;
        }
    }

    /**
     * Picks the best valid BPM from preferred (e.g. ending/beginning) or fallback (main).
     */
    public static double extractBpm(Double preferred, Double fallback) {
        if (isValidBpm(preferred)) return preferred;
        if (isValidBpm(fallback)) return fallback;
        return 0.0;
    }

    public static boolean isValidBpm(Double bpm) {
        return bpm != null && Double.isFinite(bpm) && bpm >= MIN_VALID_BPM && bpm <= MAX_VALID_BPM;
    }

    /**
     * Computes a beat-locked tempo plan between outgoing and incoming BPMs,
     * supporting direct (1x), half-time (0.5x), and double-time (2x) matching.
     */
    public static TempoPlan computeTempoPlan(double outBpm, double inBpm, double maxStretchRatio) {
        if (!isValidBpm(outBpm) || !isValidBpm(inBpm)) return TempoPlan.NONE;
        double limit = Math.max(1.02, Math.min(1.30, maxStretchRatio));
        double minRatio = 1.0 / limit;

        double[] multipliers = new double[]{1.0, 0.5, 2.0};
        double bestEffIn = 0.0;
        double bestRatio = 0.0;
        double bestDist = Double.POSITIVE_INFINITY;

        for (double mul : multipliers) {
            double effIn = inBpm * mul;
            double ratio = outBpm / effIn;
            if (ratio < minRatio || ratio > limit) continue;
            double dist = Math.abs(Math.log(ratio));
            if (dist < bestDist) {
                bestDist = dist;
                bestEffIn = effIn;
                bestRatio = ratio;
            }
        }

        if (bestEffIn <= 0.0) return TempoPlan.NONE;
        return new TempoPlan(true, outBpm, bestEffIn, (float) bestRatio);
    }

    /**
     * Returns beat-locked playback speeds for outgoing and incoming tracks at crossfade progress [0, 1].
     * Guarantees outSpeed * outBpm == inSpeed * effectiveInBpm throughout the transition.
     */
    public static SpeedPair speedsAtProgress(TempoPlan plan, float progress) {
        if (plan == null || !plan.active) return SpeedPair.UNITY;
        float p = Math.max(0.0f, Math.min(1.0f, progress));
        float smooth = p * p * (3.0f - 2.0f * p);
        double currentBpm = plan.outBpm + (plan.effectiveInBpm - plan.outBpm) * smooth;
        float outSpeed = clampSpeed((float) (currentBpm / plan.outBpm));
        float inSpeed = clampSpeed((float) (currentBpm / plan.effectiveInBpm));
        return new SpeedPair(outSpeed, inSpeed);
    }

    /**
     * Computes how many milliseconds to wait before starting the crossfade so that
     * the incoming track's first beat lands in phase with the outgoing track's beat grid.
     * Returns 0 if already aligned (within 35ms) or if beat data is unavailable.
     */
    public static long beatAlignDelayMs(long outPositionMs, int[] outBeatsMs, double outBpm) {
        return barOrBeatAlignDelayMs(outPositionMs, null, outBeatsMs, outBpm, false);
    }

    /**
     * Computes how many milliseconds to wait before starting the crossfade so that
     * the incoming track lands in phase with the outgoing bar downbeat (when preferred and close)
     * or the next outgoing beat. Returns 0 if already aligned (within 35ms) or unavailable.
     */
    public static long barOrBeatAlignDelayMs(
            long outPositionMs,
            int[] outBarsMs,
            int[] outBeatsMs,
            double outBpm,
            boolean preferBars) {
        if (outPositionMs < 0L) return 0L;
        if (preferBars && outBarsMs != null && outBarsMs.length > 0) {
            long barDelta = findNextGridDeltaMs(outPositionMs, outBarsMs);
            if (barDelta >= 0L) {
                if (barDelta <= 35L) return 0L;
                if (barDelta <= 900L) return barDelta;
            }
        }
        if (outBeatsMs == null || outBeatsMs.length == 0) return 0L;
        long delta = findNextGridDeltaMs(outPositionMs, outBeatsMs);
        if (delta <= 35L) return 0L;
        long maxWait = isValidBpm(outBpm)
                ? Math.min(MAX_BEAT_ALIGN_DELAY_MS, Math.round(60000.0 / outBpm))
                : MAX_BEAT_ALIGN_DELAY_MS;
        return delta <= maxWait ? delta : 0L;
    }

    private static long findNextGridDeltaMs(long outPositionMs, int[] gridMs) {
        int lo = 0;
        int hi = gridMs.length - 1;
        int nextIdx = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (gridMs[mid] >= outPositionMs) {
                nextIdx = mid;
                hi = mid - 1;
            } else {
                lo = mid + 1;
            }
        }
        return nextIdx >= 0 ? (gridMs[nextIdx] - outPositionMs) : -1L;
    }

    /**
     * Shapes linear crossfade progress [0, 1] according to the selected fade curve
     * (0 = equal-power, 1 = logarithmic, 2 = linear).
     */
    public static float shapedProgress(float rawProgress, int fadeCurve) {
        float p = Math.max(0.0f, Math.min(1.0f, rawProgress));
        switch (fadeCurve) {
            case 1:
                return (float) (Math.log1p(p * 9.0) / Math.log(10.0));
            case 2:
                return p;
            default:
                return (float) (0.5 - 0.5 * Math.cos(p * Math.PI));
        }
    }

    private static float clampSpeed(float speed) {
        if (!Float.isFinite(speed)) return 1.0f;
        return Math.max(0.75f, Math.min(1.35f, speed));
    }
}
