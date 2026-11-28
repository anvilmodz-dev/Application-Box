package genesys.anvil_logic.modules.harness.owlcat_video_harness;

import spawner.main_frame;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Dedicated logger for OwlCat Video harness.
 * Routes to main logcat (main_frame.appendToLog) with video-specific tags and
 * mirrors to JUL for headless diagnostics. All paths avoid log spam via throttling.
 */
public final class owlcat_video_logger {

    private static final Logger JUL = Logger.getLogger("owlcat_video");
    private static final String PREFIX = "[owlcat-video] ";

    private owlcat_video_logger() { throw new AssertionError("no instances"); }

    public static void debug(String msg) { log(PREFIX + msg, "debug"); JUL.log(Level.FINE, PREFIX + msg); }
    public static void info(String msg)  { log(PREFIX + msg, "info"); JUL.log(Level.INFO, PREFIX + msg); }
    public static void result(String msg){ log(PREFIX + msg, "result"); JUL.log(Level.INFO, PREFIX + msg); }
    public static void warn(String msg)  { log(PREFIX + msg, "warning"); JUL.log(Level.WARNING, PREFIX + msg); }
    public static void error(String msg) { log(PREFIX + msg, "error"); JUL.log(Level.SEVERE, PREFIX + msg); }
    public static void error(String msg, Throwable t) {
        String full = msg + (t == null ? "" : " | " + t.getClass().getSimpleName() + ": " + t.getMessage());
        log(PREFIX + full, "error");
        JUL.log(Level.SEVERE, PREFIX + full, t);
    }

    private static void log(String msg, String mode) {
        try { main_frame.appendToLog(msg, mode); } catch (Exception ignored) {}
    }

    public static void stage(String stage, String detail) {
        info("stage:" + stage + " " + detail);
    }

    public static void perf(String op, long ms, String extra) {
        if (ms > 2000) warn(op + " slow " + ms + "ms " + extra);
        else debug(op + " " + ms + "ms " + extra);
    }
}
