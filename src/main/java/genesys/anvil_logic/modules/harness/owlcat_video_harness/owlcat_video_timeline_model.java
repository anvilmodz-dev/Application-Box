package genesys.anvil_logic.modules.harness.owlcat_video_harness;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Timeline data model for the mini-Premiere panel.
 * Tracks: video/audio/caption clips on stacked tracks, playhead, fps, duration.
 * Lightweight, no heavy listeners; panel repaints on demand.
 */
public final class owlcat_video_timeline_model {

    public enum ClipType { VIDEO, IMAGE, AUDIO, CAPTION, TITLE, TRANSITION }
    public enum TrackKind { VIDEO, AUDIO, CAPTION }

    public static final class Clip {
        public final String id = UUID.randomUUID().toString().substring(0, 8);
        public ClipType type = ClipType.VIDEO;
        public String label = "";
        public String sourcePath = "";
        public double startSec = 0;
        public double durationSec = 2.5;
        public double trimInSec = 0;
        public double speed = 1.0;
        public Color color;
        public boolean muted = false;
        public boolean locked = false;
        public Clip(ClipType t, String label, double start, double dur) {
            this.type = t; this.label = label; this.startSec = start; this.durationSec = dur;
            this.color = colorFor(t);
        }
        public double endSec() { return startSec + durationSec; }
        private static Color colorFor(ClipType t) {
            switch (t) {
                case VIDEO: return new Color(0x6C, 0x5C, 0xE7);
                case IMAGE: return new Color(0x00, 0xE5, 0xA0);
                case AUDIO: return new Color(0x00, 0xC2, 0xFF);
                case CAPTION: return new Color(0xFF, 0xB0, 0x20);
                case TITLE: return new Color(0xFF, 0x5C, 0x7A);
                default: return new Color(0x8A, 0x90, 0xA5);
            }
        }
    }

    public static final class Track {
        public final String id = UUID.randomUUID().toString().substring(0, 6);
        public TrackKind kind;
        public String name;
        public boolean muted = false;
        public boolean locked = false;
        public boolean visible = true;
        public int height = 44;
        public final List<Clip> clips = new ArrayList<>();
        public Track(TrackKind kind, String name) { this.kind = kind; this.name = name; }
    }

    private final List<Track> tracks = new ArrayList<>();
    private double durationSec = 30.0;
    private double playheadSec = 0.0;
    private double zoom = 18.0; // pixels per second
    private int fps = 30;
    private final List<Runnable> listeners = new ArrayList<>();

    public owlcat_video_timeline_model() {
        Track v1 = new Track(TrackKind.VIDEO, "V1");
        Track v2 = new Track(TrackKind.VIDEO, "V2");
        v2.height = 34;
        Track a1 = new Track(TrackKind.AUDIO, "A1");
        Track c1 = new Track(TrackKind.CAPTION, "C1");
        c1.height = 30;
        tracks.add(v1); tracks.add(v2); tracks.add(a1); tracks.add(c1);
        // demo clips so timeline isn't empty on first open
        v1.clips.add(new Clip(ClipType.VIDEO, "Intro", 0, 4.0));
        v1.clips.add(new Clip(ClipType.IMAGE, "Hero", 4.5, 3.0));
        v1.clips.add(new Clip(ClipType.VIDEO, "Outro", 8.0, 3.5));
        a1.clips.add(new Clip(ClipType.AUDIO, "Narration", 0, 11.5));
        c1.clips.add(new Clip(ClipType.CAPTION, "Captions", 0, 11.5));
        owlcat_video_logger.debug("timeline: init tracks=" + tracks.size() + " dur=" + durationSec);
    }

    public List<Track> getTracks() { return tracks; }
    public double getDuration() { return durationSec; }
    public void setDuration(double d) { durationSec = Math.max(5, Math.min(600, d)); fire(); }
    public double getPlayhead() { return playheadSec; }
    public void setPlayhead(double s) { playheadSec = Math.max(0, Math.min(durationSec, s)); fire(); }
    public double getZoom() { return zoom; }
    public void setZoom(double z) { zoom = Math.max(6, Math.min(60, z)); fire(); }
    public int getFps() { return fps; }
    public void setFps(int f) { fps = f; }
    public int totalClips() { int n=0; for(Track t:tracks) n+=t.clips.size(); return n; }

    public void addListener(Runnable r) { if(r!=null) listeners.add(r); }
    public void removeListener(Runnable r) { listeners.remove(r); }
    private void fire() { for(Runnable r: new ArrayList<>(listeners)) try{r.run();}catch(Exception ignored){} }

    public double snap(double sec) {
        // snap to 0.1s grid and clip edges within 0.2s
        double grid = Math.round(sec * 10.0) / 10.0;
        for (Track t : tracks) for (Clip c : t.clips) {
            if (Math.abs(c.startSec - sec) < 0.18) return c.startSec;
            if (Math.abs(c.endSec() - sec) < 0.18) return c.endSec();
        }
        return grid;
    }

    public Clip hitTest(double sec, TrackKind kindFilter) {
        for (Track t : tracks) {
            if (kindFilter != null && t.kind != kindFilter) continue;
            for (Clip c : t.clips) if (sec >= c.startSec && sec <= c.endSec()) return c;
        }
        return null;
    }
}
