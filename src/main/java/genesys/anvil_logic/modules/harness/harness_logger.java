package genesys.anvil_logic.modules.harness;

import spawner.main_frame;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Central harness logger that routes every internal harness event to the main logcat
 * ({@code spawner.main_frame.appendToLog}) with a stable prefix, while also mirroring
 * to {@code java.util.logging} / stderr for headless tests.
 * Fix: ensures harness inner logic is observable in main logcat as required.
 */
public final class harness_logger {

    private static final Logger JUL = Logger.getLogger("harness");
    private static final String PREFIX = "[harness] ";

    private harness_logger() { throw new AssertionError("no instances"); }

    public static void debug(String msg) { log(msg, "debug"); JUL.log(Level.FINE, PREFIX + msg); }
    public static void info(String msg)  { log(msg, "important");  JUL.log(Level.INFO, PREFIX + msg); }
    public static void result(String msg){ log(msg, "result"); JUL.log(Level.INFO, PREFIX + msg); }
    public static void warn(String msg)  { log(msg, "warning"); JUL.log(Level.WARNING, PREFIX + msg); }
    public static void error(String msg) { log(msg, "error"); JUL.log(Level.SEVERE, PREFIX + msg); }
    public static void error(String msg, Throwable t) {
        String full = msg + (t == null ? "" : " | " + t.getClass().getSimpleName() + ": " + t.getMessage());
        log(full, "error");
        JUL.log(Level.SEVERE, PREFIX + full, t);
    }

    private static void log(String msg, String mode) {
        main_frame.appendToLog(msg,mode);
    }
}
