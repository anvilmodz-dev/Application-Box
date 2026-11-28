package genesys.anvil_logic.modules.media.audio_mastering;

import genesys.dependencies.ensure_my_tools_exist;
import genesys.task_registry;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Render engine for the Audio Mastering Studio.
 * Preferred path: bundled FFmpeg (filter graph). Fallback path: pure-Java
 * DSP (biquad EQ, compressor, soft limiter) for WAV sources when FFmpeg
 * is missing. No new Gradle dependencies in either path.
 */
public class audio_mastering_engine {

    public static final class Stem {
        public final File file;
        public final double gainDb;
        public final double pan; // -1 left .. +1 right
        public Stem(File file, double gainDb, double pan) {
            this.file = file;
            this.gainDb = gainDb;
            this.pan = pan;
        }
    }

    public static final class MasterSettings {
        public double inputGainDb;
        public double hpHz; // 0 = off
        public double lowDb;
        public double midDb;
        public double highDb;
        public double compThrDb = -18;
        public double compRatio = 3;
        public double ceilDb = -1.0;
        public double targetLufs = -14;

        public MasterSettings copy() {            MasterSettings c = new MasterSettings();
            c.inputGainDb = inputGainDb;
            c.hpHz = hpHz;
            c.lowDb = lowDb;
            c.midDb = midDb;
            c.highDb = highDb;
            c.compThrDb = compThrDb;
            c.compRatio = compRatio;
            c.ceilDb = ceilDb;
            c.targetLufs = targetLufs;
            return c;
        }

        public void copyFrom(MasterSettings o) {
            inputGainDb = o.inputGainDb;
            hpHz = o.hpHz;
            lowDb = o.lowDb;
            midDb = o.midDb;
            highDb = o.highDb;
            compThrDb = o.compThrDb;
            compRatio = o.compRatio;
            ceilDb = o.ceilDb;
            targetLufs = o.targetLufs;
        }
    }

    public static volatile Process currentProcess;
    private static volatile boolean loudnormProbed;
    private static volatile boolean loudnormOk;

    // ---------- FFmpeg locate / probe ----------

    public static String resolveFfmpeg() {
        try {
            File exe = ensure_my_tools_exist.findTool("ffmpeg.exe");
            if (exe == null) exe = ensure_my_tools_exist.findTool("ffmpeg");
            if (exe != null) return exe.getAbsolutePath();
        } catch (Exception ignored) {
        }
        try {
            Process p = new ProcessBuilder("cmd.exe", "/c", "where", "ffmpeg").start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = br.readLine();
                p.waitFor(10, TimeUnit.SECONDS);
                if (line != null && !line.trim().isEmpty() && new File(line.trim()).isFile()) return line.trim();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static synchronized boolean hasLoudnorm(String ffmpeg) {
        if (loudnormProbed) return loudnormOk;
        loudnormProbed = true;
        loudnormOk = false;
        if (ffmpeg == null) return false;
        try {
            Process p = new ProcessBuilder(ffmpeg, "-hide_banner", "-filters").redirectErrorStream(true).start();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line).append('\n');
            }
            p.waitFor(15, TimeUnit.SECONDS);
            loudnormOk = sb.toString().contains(" loudnorm ");
        } catch (Exception ignored) {
        }
        return loudnormOk;
    }

    // ---------- generic process runner ----------

    /** Runs cmd, streaming merged output lines to log. Returns exit code, -1 on cancel/timeout. */
    public static int run(List<String> cmd, long timeoutMs, Consumer<String> log) {
        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            process = pb.start();
            currentProcess = process;
            task_registry.register("ffmpeg (mastering)", process, cmd);
            try (BufferedReader br = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (currentProcess == null) {
                        process.destroyForcibly();
                        return -1;
                    }
                    if (log != null) log.accept(line);
                }
            }
            boolean done;
            if (timeoutMs > 0) {
                done = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            } else {
                process.waitFor();
                done = true;
            }
            if (!done) {
                process.destroyForcibly();
                return -1;
            }
            return process.exitValue();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            if (process != null) process.destroyForcibly();
            return -1;
        } catch (Exception e) {
            if (log != null) log.accept("Process failed: " + e.getMessage());
            return -1;
        } finally {
            currentProcess = null;
        }
    }

    public static void cancel() {
        Process p = currentProcess;
        currentProcess = null;
        if (p != null) {
            try { p.destroyForcibly(); } catch (Exception ignored) {}
        }
    }

    // ---------- FFmpeg decode / measure ----------

    public static File decodeToWav(String ffmpeg, File src, File workDir) throws Exception {
        String base = src.getName().replaceAll("[^A-Za-z0-9]+", "_");
        File out = new File(workDir, "dec_" + base + ".wav");
        if (out.isFile() && out.length() > 0) return out;
        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpeg);
        cmd.add("-y");
        cmd.add("-i");
        cmd.add(src.getAbsolutePath());
        cmd.add("-ac");
        cmd.add("2");
        cmd.add("-ar");
        cmd.add("44100");
        cmd.add("-sample_fmt");
        cmd.add("s16");
        cmd.add(out.getAbsolutePath());
        final StringBuilder err = new StringBuilder();
        int code = run(cmd, 10L * 60 * 1000, err::append);
        if (code != 0 || !out.isFile()) throw new Exception("decode failed for " + src.getName());
        return out;
    }

    /** Quick peak/RMS hint via astats. Returns "peakDb,rmsDb" or null. */
    public static double[] measureAstats(String ffmpeg, File wav) {
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(ffmpeg);
            cmd.add("-hide_banner");
            cmd.add("-i");
            cmd.add(wav.getAbsolutePath());
            cmd.add("-filter:a");
            cmd.add("astats=metadata=1:reset=0");
            cmd.add("-f");
            cmd.add("null");
            cmd.add("-");
            StringBuilder sb = new StringBuilder();
            run(cmd, 5L * 60 * 1000, line -> sb.append(line).append('\n'));
            double peak = Double.NEGATIVE_INFINITY;
            double rmsSum = 0;
            int rmsN = 0;
            for (String line : sb.toString().split("\n")) {
                String t = line.trim();
                if (t.startsWith("Peak level dB:")) {
                    try { peak = Math.max(peak, Double.parseDouble(t.substring(15).trim())); } catch (Exception ignored) {}
                } else if (t.startsWith("RMS level dB:")) {
                    try { rmsSum += Double.parseDouble(t.substring(14).trim()); rmsN++; } catch (Exception ignored) {}
                }
            }
            if (rmsN == 0) return null;
            return new double[]{peak, rmsSum / rmsN};
        } catch (Exception ignored) {
            return null;
        }
    }

    // ---------- FFmpeg render ----------

    private static double dbToGain(double db) {
        return Math.pow(10.0, db / 20.0);
    }

    /** Equal-power balance gains for pan -1..1. Returns {left, right}. */
    private static double[] panGains(double pan) {
        double p = Math.max(-1.0, Math.min(1.0, pan));
        double ang = (p + 1.0) * Math.PI / 4.0;
        return new double[]{Math.cos(ang), Math.sin(ang)};
    }

    public static String buildFilterGraph(List<Stem> stems, MasterSettings s, boolean useLoudnorm) {
        StringBuilder fc = new StringBuilder();
        for (int i = 0; i < stems.size(); i++) {
            Stem st = stems.get(i);
            double[] pg = panGains(st.pan);
            // Gain BEFORE the channel name: this FFmpeg generation rejects "c0*0.7" postfix form.
            fc.append('[').append(i).append(":a]volume=").append(String.format(java.util.Locale.US, "%.4f", dbToGain(st.gainDb)));
            fc.append(",pan=stereo|c0=").append(String.format(java.util.Locale.US, "%.4f", pg[0])).append("*c0");
            fc.append("|c1=").append(String.format(java.util.Locale.US, "%.4f", pg[1])).append("*c1");
            fc.append("[s").append(i).append("];");
        }
        if (stems.size() > 1) {
            for (int i = 0; i < stems.size(); i++) fc.append("[s").append(i).append(']');
            fc.append("amix=inputs=").append(stems.size()).append(":normalize=0[mix];");
        } else {
            fc.append("[s0]anull[mix];");
        }
        StringBuilder m = new StringBuilder("[mix]");
        m.append("volume=").append(String.format(java.util.Locale.US, "%.4f", dbToGain(s.inputGainDb)));
        if (s.hpHz > 0) m.append(",highpass=f=").append((int) s.hpHz);
        m.append(",lowshelf=f=250:g=").append(fmt1(s.lowDb));
        m.append(",equalizer=f=2500:t=q:w=1:g=").append(fmt1(s.midDb));
        m.append(",highshelf=f=8000:g=").append(fmt1(s.highDb));
        m.append(",acompressor=threshold=").append(String.format(java.util.Locale.US, "%.6f", dbToGain(s.compThrDb))).append(":ratio=").append(fmt1(s.compRatio)).append(":attack=20:release=200");
        m.append(",alimiter=limit=").append(String.format(java.util.Locale.US, "%.4f", dbToGain(s.ceilDb)));
        if (useLoudnorm) {
            m.append(",loudnorm=I=").append(fmt1(s.targetLufs)).append(":TP=-1.5:LRA=11:linear=true");
        }
        m.append("[aout]");
        fc.append(m);
        return fc.toString();
    }

    private static String fmt1(double v) {
        return String.format(java.util.Locale.US, "%.1f", v);
    }

    /** Renders stems through FFmpeg. Returns true on success. */
    public static boolean renderFfmpeg(String ffmpeg, List<Stem> stems, MasterSettings s, File outFile, Consumer<String> log) {
        try {
            boolean loud = hasLoudnorm(ffmpeg);
            if (!loud && log != null) log.accept("loudnorm filter missing - rendering with limiter + ceiling only.");
            String graph = buildFilterGraph(stems, s, loud);
            // Systematic guard: validate the graph with a 2-second null render first,
            // so a rejected filter fails fast instead of after a full-length render.
            if (!validateGraph(ffmpeg, stems, graph, log)) {
                if (log != null) {
                    log.accept("Filter graph rejected by this FFmpeg build. Graph was:");
                    log.accept(graph);
                }
                return false;
            }
            List<String> cmd = new ArrayList<>();
            cmd.add(ffmpeg);
            cmd.add("-y");
            for (Stem st : stems) {
                cmd.add("-i");
                cmd.add(st.file.getAbsolutePath());
            }
            cmd.add("-filter_complex");
            cmd.add(graph);
            cmd.add("-map");
            cmd.add("[aout]");
            String name = outFile.getName().toLowerCase();
            if (name.endsWith(".mp3")) {
                cmd.add("-codec:a");
                cmd.add("libmp3lame");
                cmd.add("-b:a");
                cmd.add("320k");
            } else {
                cmd.add("-codec:a");
                cmd.add("pcm_s16le");
            }
            cmd.add(outFile.getAbsolutePath());
            int code = run(cmd, 30L * 60 * 1000, log);
            return code == 0 && outFile.isFile() && outFile.length() > 0;
        } catch (Exception e) {
            if (log != null) log.accept("Render failed: " + e.getMessage());
            return false;
        }
    }

    /** Runs the real input files through the real graph but discards output after 2s. */
    private static boolean validateGraph(String ffmpeg, List<Stem> stems, String graph, Consumer<String> log) {
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(ffmpeg);
            cmd.add("-v");
            cmd.add("error");
            for (Stem st : stems) {
                cmd.add("-i");
                cmd.add(st.file.getAbsolutePath());
            }
            cmd.add("-filter_complex");
            cmd.add(graph);
            cmd.add("-map");
            cmd.add("[aout]");
            cmd.add("-t");
            cmd.add("2");
            cmd.add("-f");
            cmd.add("null");
            cmd.add("-");
            StringBuilder err = new StringBuilder();
            int code = run(cmd, 60 * 1000, line -> err.append(line).append('\n'));
            if (code != 0 && log != null) log.accept("Graph validation failed: " + err.toString().trim());
            return code == 0;
        } catch (Exception e) {
            if (log != null) log.accept("Graph validation error: " + e.getMessage());
            return false;
        }
    }

    // ---------- pure-Java fallback DSP (WAV only) ----------

    private static final class Biquad {
        // RBJ cookbook, Direct Form I, per-channel state
        double b0, b1, b2, a1, a2;
        double x1l, x2l, y1l, y2l, x1r, x2r, y1r, y2r;

        static Biquad peaking(double fs, double freq, double q, double gainDb) {
            double a = Math.pow(10, gainDb / 40.0);
            double w = 2 * Math.PI * freq / fs;
            double alpha = Math.sin(w) / (2 * q);
            double cw = Math.cos(w);
            Biquad b = new Biquad();
            b.b0 = 1 + alpha * a;
            b.b1 = -2 * cw;
            b.b2 = 1 - alpha * a;
            double a0 = 1 + alpha / a;
            double a1 = -2 * cw;
            double a2 = 1 - alpha / a;
            b.norm(a0, a1, a2);
            return b;
        }

        static Biquad lowShelf(double fs, double freq, double gainDb) {
            double a = Math.pow(10, gainDb / 40.0);
            double w = 2 * Math.PI * freq / fs;
            double alpha = Math.sin(w) / (2 * 0.9);
            double cw = Math.cos(w);
            double sq = 2 * Math.sqrt(a) * alpha;
            Biquad b = new Biquad();
            b.b0 = a * ((a + 1) - (a - 1) * cw + sq);
            b.b1 = 2 * a * ((a - 1) - (a + 1) * cw);
            b.b2 = a * ((a + 1) - (a - 1) * cw - sq);
            double a0 = (a + 1) + (a - 1) * cw + sq;
            double a1 = -2 * ((a - 1) + (a + 1) * cw);
            double a2 = (a + 1) + (a - 1) * cw - sq;
            b.norm(a0, a1, a2);
            return b;
        }

        static Biquad highShelf(double fs, double freq, double gainDb) {
            double a = Math.pow(10, gainDb / 40.0);
            double w = 2 * Math.PI * freq / fs;
            double alpha = Math.sin(w) / (2 * 0.9);
            double cw = Math.cos(w);
            double sq = 2 * Math.sqrt(a) * alpha;
            Biquad b = new Biquad();
            b.b0 = a * ((a + 1) + (a - 1) * cw + sq);
            b.b1 = -2 * a * ((a - 1) + (a + 1) * cw);
            b.b2 = a * ((a + 1) + (a - 1) * cw - sq);
            double a0 = (a + 1) - (a - 1) * cw + sq;
            double a1 = 2 * ((a - 1) - (a + 1) * cw);
            double a2 = (a + 1) - (a - 1) * cw - sq;
            b.norm(a0, a1, a2);
            return b;
        }

        static Biquad highPass(double fs, double freq) {
            double w = 2 * Math.PI * freq / fs;
            double alpha = Math.sin(w) / (2 * 0.7071);
            double cw = Math.cos(w);
            Biquad b = new Biquad();
            b.b0 = (1 + cw) / 2;
            b.b1 = -(1 + cw);
            b.b2 = (1 + cw) / 2;
            double a0 = 1 + alpha;
            double a1 = -2 * cw;
            double a2 = 1 - alpha;
            b.norm(a0, a1, a2);
            return b;
        }

        private void norm(double a0, double a1, double a2) {
            b0 /= a0;
            b1 /= a0;
            b2 /= a0;
            this.a1 = a1 / a0;
            this.a2 = a2 / a0;
        }

        double[] process(double l, double r) {
            double yl = b0 * l + b1 * x1l + b2 * x2l - a1 * y1l - a2 * y2l;
            x2l = x1l;
            x1l = l;
            y2l = y1l;
            y1l = yl;
            double yr = b0 * r + b1 * x1r + b2 * x2r - a1 * y1r - a2 * y2r;
            x2r = x1r;
            x1r = r;
            y2r = y1r;
            y1r = yr;
            return new double[]{yl, yr};
        }
    }

    private static float[] resampleLinear(float[] in, int fromRate, int toRate) {
        if (fromRate == toRate || in.length == 0) return in;
        int outLen = (int) Math.round(in.length * (toRate / (double) fromRate));
        if (outLen < 1) outLen = 1;
        float[] out = new float[outLen];
        for (int i = 0; i < outLen; i++) {
            double pos = i * (fromRate / (double) toRate);
            int idx = (int) pos;
            double frac = pos - idx;
            float a = in[Math.min(idx, in.length - 1)];
            float b = in[Math.min(idx + 1, in.length - 1)];
            out[i] = (float) (a + (b - a) * frac);
        }
        return out;
    }

    /** Pure-Java mix + master to 16-bit WAV. Throws on unreadable (non-WAV) sources. */
    public static void renderJava(List<Stem> stems, MasterSettings s, File outWav, Consumer<String> log) throws Exception {
        List<audio_analysis.Samples> decoded = new ArrayList<>();
        int rate = 44100;
        for (Stem st : stems) {
            audio_analysis.Samples sm = audio_analysis.readWav(st.file);
            if (sm == null) throw new Exception("Cannot read " + st.file.getName() + " without FFmpeg (WAV only in fallback mode).");
            decoded.add(sm);
            rate = Math.max(rate, sm.sampleRate);
        }
        int frames = 0;
        List<float[]> mixL = new ArrayList<>();
        List<float[]> mixR = new ArrayList<>();
        for (int i = 0; i < stems.size(); i++) {
            Stem st = stems.get(i);
            audio_analysis.Samples sm = decoded.get(i);
            float[] l = resampleLinear(sm.left, sm.sampleRate, rate);
            float[] rIn = sm.stereo() ? resampleLinear(sm.right, sm.sampleRate, rate) : null;
            float[] r = new float[l.length];
            double g = dbToGain(st.gainDb);
            double[] pg = panGains(st.pan);
            for (int f = 0; f < l.length; f++) {
                float lv = l[f];
                float rv = rIn != null ? (f < rIn.length ? rIn[f] : 0f) : lv;
                l[f] = (float) (lv * g * pg[0]);
                r[f] = (float) (rv * g * pg[1]);
            }
            mixL.add(l);
            mixR.add(r);
            frames = Math.max(frames, l.length);
        }
        List<Biquad> chain = new ArrayList<>();
        if (s.hpHz > 0) chain.add(Biquad.highPass(rate, Math.min(s.hpHz, rate * 0.45)));
        chain.add(Biquad.lowShelf(rate, 250, s.lowDb));
        chain.add(Biquad.peaking(rate, 2500, 1.0, s.midDb));
        chain.add(Biquad.highShelf(rate, 8000, s.highDb));

        double inG = dbToGain(s.inputGainDb);
        double thrLin = dbToGain(s.compThrDb);
        double atk = Math.exp(-1.0 / (rate * 0.02));
        double rel = Math.exp(-1.0 / (rate * 0.2));
        double env = 0;
        double[] outL = new double[frames];
        double[] outR = new double[frames];
        for (int f = 0; f < frames; f++) {
            double l = 0, r = 0;
            for (int i = 0; i < mixL.size(); i++) {
                float[] ll = mixL.get(i);
                float[] rr = mixR.get(i);
                if (f < ll.length) l += ll[f];
                if (f < rr.length) r += rr[f];
            }
            l *= inG;
            r *= inG;
            for (Biquad b : chain) {
                double[] y = b.process(l, r);
                l = y[0];
                r = y[1];
            }
            double peak = Math.max(Math.abs(l), Math.abs(r));
            env = peak > env ? atk * env + (1 - atk) * peak : rel * env + (1 - rel) * peak;
            double gr = 1.0;
            if (env > thrLin && s.compRatio > 1.0) {
                double overDb = 20 * Math.log10(env / thrLin);
                double outDb = overDb / s.compRatio;
                gr = dbToGain(outDb - overDb);
            }
            l *= gr;
            r *= gr;
            // soft-clip limiter
            l = Math.tanh(l * 1.2) / 1.2;
            r = Math.tanh(r * 1.2) / 1.2;
            outL[f] = l;
            outR[f] = r;
        }
        double peak = 0;
        for (int f = 0; f < frames; f++) peak = Math.max(peak, Math.max(Math.abs(outL[f]), Math.abs(outR[f])));
        double norm = peak > 0 ? dbToGain(s.ceilDb) / peak : 1.0;
        writeWav16(outWav, outL, outR, rate, norm);
        if (log != null) log.accept("Java fallback render complete (" + frames + " frames @ " + rate + " Hz).");
    }

    public static void writeWav16(File out, double[] left, double[] right, int rate, double gain) throws Exception {
        int frames = left.length;
        int dataLen = frames * 4;
        ByteBuffer bb = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN);
        bb.put("RIFF".getBytes("ASCII"));
        bb.putInt(36 + dataLen);
        bb.put("WAVE".getBytes("ASCII"));
        bb.put("fmt ".getBytes("ASCII"));
        bb.putInt(16);
        bb.putShort((short) 1);
        bb.putShort((short) 2);
        bb.putInt(rate);
        bb.putInt(rate * 4);
        bb.putShort((short) 4);
        bb.putShort((short) 16);
        bb.put("data".getBytes("ASCII"));
        bb.putInt(dataLen);
        for (int i = 0; i < frames; i++) {
            int sl = (int) Math.max(-32768, Math.min(32767, Math.round(left[i] * gain * 32767)));
            int sr = (int) Math.max(-32768, Math.min(32767, Math.round(right[i] * gain * 32767)));
            bb.putShort((short) sl);
            bb.putShort((short) sr);
        }
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write(bb.array());
        }
    }

    /** Decodes any format to float samples for analysis/waveform (ffmpeg) or reads WAV directly. */
    public static audio_analysis.Samples loadForAnalysis(String ffmpeg, File src, File workDir) {
        try {
            audio_analysis.Samples direct = audio_analysis.readWav(src);
            if (direct != null) return direct;
            if (ffmpeg == null) return null;
            File wav = decodeToWav(ffmpeg, src, workDir);
            return audio_analysis.readWav(wav);
        } catch (Exception ignored) {
            return null;
        }
    }

}
