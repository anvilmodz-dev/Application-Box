package genesys.anvil_logic.modules.media.audio_mastering;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

/**
 * Pure-Java audio analysis (no FFmpeg needed).
 * Reads 16-bit PCM WAV and reports peak, RMS, crest factor, DC offset,
 * clipping, stereo balance and mono-compatibility correlation.
 */
public class audio_analysis {

    public static final class Samples {
        public final float[] left;
        public final float[] right; // null when mono
        public final int sampleRate;
        public final int frames;
        Samples(float[] left, float[] right, int sampleRate) {
            this.left = left;
            this.right = right;
            this.sampleRate = sampleRate;
            this.frames = left.length;
        }
        public boolean stereo() { return right != null; }
    }

    public static final class Stats {
        public String fileName = "";
        public double durationSec;
        public int sampleRate;
        public int channels;
        public double peakDb = Double.NEGATIVE_INFINITY;
        public double rmsDb = Double.NEGATIVE_INFINITY;
        public double crestDb;
        public double dcOffset;
        public double clipPercent;
        public double balanceDb; // + means left louder
        public double correlation = 1.0; // mono: 1.0
    }

    /** Reads WAV/PCM via AudioSystem. Returns null for unsupported formats (e.g. MP3). */
    public static Samples readWav(File f) {
        if (f == null || !f.isFile()) return null;
        AudioInputStream in = null;
        try {
            AudioInputStream src = AudioSystem.getAudioInputStream(f);
            AudioFormat base = src.getFormat();
            int channels = Math.min(2, Math.max(1, base.getChannels()));
            AudioFormat pcm = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED,
                    base.getSampleRate(), 16, channels, channels * 2, base.getSampleRate(), false);
            in = AudioSystem.getAudioInputStream(pcm, src);
            List<Float> l = new ArrayList<>();
            List<Float> r = new ArrayList<>();
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) {
                int frames = n / (channels * 2);
                for (int i = 0; i < frames; i++) {
                    int off = i * channels * 2;
                    int s0 = (short) ((buf[off + 1] << 8) | (buf[off] & 0xFF));
                    l.add(s0 / 32768f);
                    if (channels == 2) {
                        int s1 = (short) ((buf[off + 3] << 8) | (buf[off + 2] & 0xFF));
                        r.add(s1 / 32768f);
                    }
                }
            }
            float[] left = toArray(l);
            float[] right = channels == 2 ? toArray(r) : null;
            return new Samples(left, right, (int) base.getSampleRate());
        } catch (Exception ignored) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) {}
        }
    }

    private static float[] toArray(List<Float> list) {
        float[] out = new float[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
        return out;
    }

    public static Stats analyze(Samples s, String fileName) {
        Stats st = new Stats();
        st.fileName = fileName == null ? "" : fileName;
        st.sampleRate = s.sampleRate;
        st.channels = s.stereo() ? 2 : 1;
        st.durationSec = s.frames / (double) s.sampleRate;
        double peak = 0, sumSq = 0, sum = 0, sumL = 0, sumR = 0, sumSqL = 0, sumSqR = 0, sumLR = 0;
        long clips = 0;
        long total = 0;
        for (int i = 0; i < s.frames; i++) {
            float lv = s.left[i];
            float rv = s.stereo() ? s.right[i] : lv;
            double a = Math.max(Math.abs(lv), Math.abs(rv));
            if (a > peak) peak = a;
            sumSq += (lv * lv + rv * rv) / 2.0;
            sum += (lv + rv) / 2.0;
            sumL += lv * lv;
            sumR += rv * rv;
            sumLR += lv * rv;
            if (Math.abs(lv) >= 0.999f || Math.abs(rv) >= 0.999f) clips++;
            total++;
        }
        if (total == 0) return st;
        double rms = Math.sqrt(sumSq / total);
        st.peakDb = peak <= 0 ? Double.NEGATIVE_INFINITY : 20 * Math.log10(peak);
        st.rmsDb = rms <= 0 ? Double.NEGATIVE_INFINITY : 20 * Math.log10(rms);
        st.crestDb = (Double.isInfinite(st.peakDb) || Double.isInfinite(st.rmsDb)) ? 0 : st.peakDb - st.rmsDb;
        st.dcOffset = sum / total;
        st.clipPercent = 100.0 * clips / total;
        double rmsL = Math.sqrt(sumL / total);
        double rmsR = Math.sqrt(sumR / total);
        if (rmsL > 0 && rmsR > 0) st.balanceDb = 20 * Math.log10(rmsL / rmsR);
        if (s.stereo() && sumSqL > 0 && sumSqR > 0) st.correlation = sumLR / Math.sqrt(sumSqL * sumSqR);
        return st;
    }

    private static String db(double v) {
        if (Double.isInfinite(v) || Double.isNaN(v)) return "-inf dB";
        return String.format("%.1f dB", v);
    }

    public static String report(Stats st) {
        StringBuilder sb = new StringBuilder();
        sb.append("File: ").append(st.fileName).append("\n");
        sb.append(String.format("Length: %.1fs  %d Hz  %s\n", st.durationSec, st.sampleRate, st.channels == 2 ? "stereo" : "mono"));
        sb.append("Peak: ").append(db(st.peakDb)).append("   RMS: ").append(db(st.rmsDb));
        sb.append(String.format("   Crest: %.1f dB\n", st.crestDb));
        sb.append(String.format("DC offset: %.4f   Clipped samples: %.3f%%\n", st.dcOffset, st.clipPercent));
        if (st.channels == 2) {
            sb.append(String.format("L/R balance: %+.1f dB   Stereo correlation: %+.2f%s\n", st.balanceDb, st.correlation,
                    st.correlation < 0.3 ? "  (phase risk - check mono!)" : ""));
        }
        if (st.clipPercent > 0.1) sb.append("WARNING: audible clipping likely - lower input gain.\n");
        if (st.peakDb > -1.0) sb.append("NOTE: almost no headroom - leave at least -1 dBFS true peak.\n");
        if (st.crestDb > 0 && st.crestDb < 6) sb.append("NOTE: very dense mix (low crest) - go easy on the limiter.\n");
        if (st.crestDb > 18) sb.append("NOTE: very dynamic material - compressor will help glue it.\n");
        return sb.toString();
    }

    /** Min/max peak pairs per column for waveform painting. */
    public static float[][] waveform(Samples s, int columns) {
        float[][] out = new float[Math.max(1, columns)][2];
        if (s.frames == 0) return out;
        int per = Math.max(1, s.frames / out.length);
        for (int c = 0; c < out.length; c++) {
            float mn = 1f, mx = -1f;
            int start = c * per;
            int end = Math.min(s.frames, start + per);
            for (int i = start; i < end; i++) {
                float v = s.stereo() ? (s.left[i] + s.right[i]) / 2f : s.left[i];
                if (v < mn) mn = v;
                if (v > mx) mx = v;
            }
            out[c][0] = mn;
            out[c][1] = mx;
        }
        return out;
    }
}
