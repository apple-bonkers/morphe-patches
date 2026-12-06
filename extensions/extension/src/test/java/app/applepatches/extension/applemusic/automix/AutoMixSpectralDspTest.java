package app.applepatches.extension.applemusic.automix;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AutoMixSpectralDspTest {
    private static final int SAMPLE_RATE = 48000;
    private static final int FRAMES = 2048;

    private static ByteBuffer sineStereo16(double freqHz, double leftAmp, double rightAmp) {
        ByteBuffer buf = ByteBuffer.allocate(FRAMES * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < FRAMES; i++) {
            double s = Math.sin(2.0 * Math.PI * freqHz * i / SAMPLE_RATE);
            buf.putShort((short) Math.round(s * leftAmp * 16000.0));
            buf.putShort((short) Math.round(s * rightAmp * 16000.0));
        }
        buf.flip();
        return buf;
    }

    private static ByteBuffer sineStereoFloat(double freqHz, double leftAmp, double rightAmp) {
        ByteBuffer buf = ByteBuffer.allocate(FRAMES * 8).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < FRAMES; i++) {
            float s = (float) Math.sin(2.0 * Math.PI * freqHz * i / SAMPLE_RATE);
            buf.putFloat((float) (s * leftAmp * 0.5));
            buf.putFloat((float) (s * rightAmp * 0.5));
        }
        buf.flip();
        return buf;
    }

    private static double rms16(ByteBuffer buf) {
        ByteBuffer d = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        double sum = 0;
        int n = 0;
        for (int i = 0; i + 1 < d.limit(); i += 2) {
            double v = d.getShort(i) / 32768.0;
            sum += v * v;
            n++;
        }
        return Math.sqrt(sum / Math.max(1, n));
    }

    private static double rmsFloat(ByteBuffer buf) {
        ByteBuffer d = buf.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        double sum = 0;
        int n = 0;
        for (int i = 0; i + 3 < d.limit(); i += 4) {
            double v = d.getFloat(i);
            assertTrue("Sample must stay finite and bounded", Double.isFinite(v) && Math.abs(v) <= 1.0);
            sum += v * v;
            n++;
        }
        return Math.sqrt(sum / Math.max(1, n));
    }

    @Test
    public void outgoingDropsBassEarlyAndDucksCenterVocals() {
        ByteBuffer bassOrig = sineStereo16(80.0, 1.0, 1.0);
        double bassBefore = rms16(bassOrig);
        AutoMixSpectralDsp.ProcessorState ps = new AutoMixSpectralDsp.ProcessorState();
        AutoMixSpectralDsp.processBufferInPlace(
                bassOrig, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_16BIT,
                AutoMixSpectralDsp.ROLE_OUTGOING, 0.70f, 0.85f, 0);
        double bassAfter = rms16(bassOrig);
        assertTrue("Outgoing 80Hz bass should be strongly attenuated", bassAfter < bassBefore * 0.45);

        // Center-panned 1kHz vocal vs side-panned 1kHz stereo synth
        ByteBuffer centerVocal = sineStereo16(1000.0, 1.0, 1.0);
        double centerBefore = rms16(centerVocal);
        ps.resetFilters();
        AutoMixSpectralDsp.processBufferInPlace(
                centerVocal, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_16BIT,
                AutoMixSpectralDsp.ROLE_OUTGOING, 0.85f, 0.90f, 0);
        double centerAfter = rms16(centerVocal);

        ByteBuffer sideSynth = sineStereo16(1000.0, 1.0, -1.0);
        double sideBefore = rms16(sideSynth);
        ps.resetFilters();
        AutoMixSpectralDsp.processBufferInPlace(
                sideSynth, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_16BIT,
                AutoMixSpectralDsp.ROLE_OUTGOING, 0.85f, 0.90f, 0);
        double sideAfter = rms16(sideSynth);

        assertTrue("Center vocal should duck more than side stereo", (centerAfter / centerBefore) < (sideAfter / sideBefore));
    }

    @Test
    public void incomingHoldsBassThenSwapsInCleanlyOnFloatPcm() {
        ByteBuffer earlyBass = sineStereoFloat(80.0, 1.0, 1.0);
        double before = rmsFloat(earlyBass);
        AutoMixSpectralDsp.ProcessorState ps = new AutoMixSpectralDsp.ProcessorState();
        AutoMixSpectralDsp.processBufferInPlace(
                earlyBass, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_FLOAT,
                AutoMixSpectralDsp.ROLE_INCOMING, 0.15f, 0.85f, 2);
        double earlyAfter = rmsFloat(earlyBass);

        ByteBuffer lateBass = sineStereoFloat(80.0, 1.0, 1.0);
        ps.resetFilters();
        AutoMixSpectralDsp.processBufferInPlace(
                lateBass, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_FLOAT,
                AutoMixSpectralDsp.ROLE_INCOMING, 0.90f, 0.85f, 2);
        double lateAfter = rmsFloat(lateBass);

        assertTrue("Incoming bass early should be quieter than late", earlyAfter < before * 0.45 && lateAfter > earlyAfter * 2.0);
    }

    @Test
    public void passthroughWhenRoleNoneOrZeroSeparation() {
        ByteBuffer orig = sineStereo16(440.0, 1.0, 0.5);
        ByteBuffer copy = ByteBuffer.allocate(orig.remaining()).order(ByteOrder.LITTLE_ENDIAN);
        copy.put(orig.duplicate());
        copy.flip();

        AutoMixSpectralDsp.ProcessorState ps = new AutoMixSpectralDsp.ProcessorState();
        AutoMixSpectralDsp.processBufferInPlace(
                copy, ps, SAMPLE_RATE, AutoMixSpectralDsp.ENCODING_PCM_16BIT,
                AutoMixSpectralDsp.ROLE_NONE, 0.5f, 0.8f, 0);
        assertEquals(orig, copy);
    }
}
