package app.applepatches.extension.applemusic.automix;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AutoMixMathTest {
    @Test
    public void directTempoMatchLocksBeatsAcrossEntireRamp() {
        AutoMixMath.TempoPlan plan = AutoMixMath.computeTempoPlan(120.0, 128.0, 1.15);
        assertTrue(plan.active);
        assertEquals(120.0, plan.outBpm, 0.001);
        assertEquals(128.0, plan.effectiveInBpm, 0.001);
        assertEquals(120.0f / 128.0f, plan.initialInSpeed, 0.0005f);

        AutoMixMath.SpeedPair start = AutoMixMath.speedsAtProgress(plan, 0.0f);
        assertEquals(1.0f, start.outSpeed, 0.0005f);
        assertEquals(120.0f / 128.0f, start.inSpeed, 0.0005f);

        AutoMixMath.SpeedPair mid = AutoMixMath.speedsAtProgress(plan, 0.5f);
        assertEquals(mid.outSpeed * plan.outBpm, mid.inSpeed * plan.effectiveInBpm, 0.05);

        AutoMixMath.SpeedPair end = AutoMixMath.speedsAtProgress(plan, 1.0f);
        assertEquals(128.0f / 120.0f, end.outSpeed, 0.0005f);
        assertEquals(1.0f, end.inSpeed, 0.0005f);
    }

    @Test
    public void halfAndDoubleTimeMatchingWorks() {
        AutoMixMath.TempoPlan half = AutoMixMath.computeTempoPlan(72.0, 140.0, 1.15);
        assertTrue(half.active);
        assertEquals(70.0, half.effectiveInBpm, 0.001);
        assertEquals(72.0f / 70.0f, half.initialInSpeed, 0.001f);

        AutoMixMath.TempoPlan dbl = AutoMixMath.computeTempoPlan(140.0, 72.0, 1.15);
        assertTrue(dbl.active);
        assertEquals(144.0, dbl.effectiveInBpm, 0.001);
        assertEquals(140.0f / 144.0f, dbl.initialInSpeed, 0.001f);
    }

    @Test
    public void extremeTempoGapFallsBackToStandardCrossfade() {
        AutoMixMath.TempoPlan plan = AutoMixMath.computeTempoPlan(95.0, 130.0, 1.15);
        assertFalse(plan.active);
        AutoMixMath.SpeedPair speeds = AutoMixMath.speedsAtProgress(plan, 0.5f);
        assertEquals(1.0f, speeds.outSpeed, 0.0001f);
        assertEquals(1.0f, speeds.inSpeed, 0.0001f);
    }

    @Test
    public void beatAlignDelayFindsNextBeatWithinOneBeatWindow() {
        int[] beats = new int[]{1000, 1500, 2000, 2500};
        assertEquals(200L, AutoMixMath.beatAlignDelayMs(1300L, beats, 120.0));
        assertEquals(0L, AutoMixMath.beatAlignDelayMs(1480L, beats, 120.0));
        assertEquals(0L, AutoMixMath.beatAlignDelayMs(2600L, beats, 120.0));

        int[] bars = new int[]{1000, 3000};
        assertEquals(500L, AutoMixMath.barOrBeatAlignDelayMs(2500L, bars, beats, 120.0, true));
    }

    @Test
    public void transitionScorerRewardsHarmonicMatchAndProtectsCompetingVocals() {
        AutoMixMath.TempoPlan plan = AutoMixMath.computeTempoPlan(122.0, 124.0, 1.15);
        AutoMixTransitionScorer.Features clean = new AutoMixTransitionScorer.Features(
                122.0, 124.0, 0.75, 0.72, 0.30, 0.35, -9.0, -9.5, "C", "major", "G", "major");
        AutoMixTransitionScorer.TransitionProfile cleanProfile =
                AutoMixTransitionScorer.score(clean, plan, true);
        assertTrue(cleanProfile.compatibilityScore > 0.78f);
        assertTrue(cleanProfile.preferBarAlignment);
        assertEquals(0.90f, cleanProfile.progressAcceleration, 0.01f);

        AutoMixTransitionScorer.Features vocalClash = new AutoMixTransitionScorer.Features(
                122.0, 124.0, 0.75, 0.72, 0.90, 0.85, -9.0, -9.5, "C", "major", "F#", "minor");
        AutoMixTransitionScorer.TransitionProfile clashProfile =
                AutoMixTransitionScorer.score(vocalClash, plan, true);
        assertTrue(clashProfile.progressAcceleration > 1.35f);
    }
}

