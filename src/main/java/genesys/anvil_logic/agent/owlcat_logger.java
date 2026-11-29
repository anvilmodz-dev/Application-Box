package genesys.anvil_logic.agent;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import genesys.memory.local_storage;
import spawner.main_frame;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.AtomicMoveNotSupportedException;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Central OwlCat logger routed to the main logcat. */
public final class owlcat_logger {
    private static final Logger JUL = Logger.getLogger("owlcat");
    private static final String PREFIX = "[owlcat] ";
    private owlcat_logger() { throw new AssertionError("no instances"); }
    public static void debug(String msg) { log(msg, "debug"); JUL.log(Level.FINE, PREFIX + msg); }
    public static void info(String msg)  { log(msg, "important"); JUL.log(Level.INFO, PREFIX + msg); }
    public static void result(String msg){ log(msg, "result"); JUL.log(Level.INFO, PREFIX + msg); }
    public static void warn(String msg)  { log(msg, "warning"); JUL.log(Level.WARNING, PREFIX + msg); }
    public static void error(String msg) { log(msg, "error"); JUL.log(Level.SEVERE, PREFIX + msg); }
    public static void error(String msg, Throwable t) {
        String full = msg + (t == null ? "" : " | " + t.getClass().getSimpleName() + ": " + t.getMessage());
        log(full, "error");
        JUL.log(Level.SEVERE, PREFIX + full, t);
    }
    private static void log(String msg, String mode) {
        main_frame.appendToLog(msg, mode);
    }
}
