package genesys.anvil_logic.modules.harness;

import java.io.File;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class harness_session_hub {

    private static final Map<String, harness_session> active = new ConcurrentHashMap<>();
    private static ExecutorService executor;
    private static ScheduledExecutorService pruner;
    private static final int PRUNE_HOURS = 2;
    private static final int MAX_ACTIVE_SESSIONS = 32;

    static {
        ensurePruner();
    }

    private harness_session_hub() { throw new AssertionError("no instances"); }

    public static synchronized harness_session create(File projectRoot) {
        if (active.size() >= MAX_ACTIVE_SESSIONS) {
            harness_logger.warn("hub: max active sessions reached " + MAX_ACTIVE_SESSIONS + " - pruning aggressively");
            pruneAggressive();
        }
        harness_session s = new harness_session(projectRoot);
        active.put(s.id, s);
        harness_logger.info("hub: created session " + s.id.substring(0,8) + " root=" + (projectRoot==null?"null":projectRoot.getAbsolutePath()) + " total=" + active.size());
        prune();
        return s;
    }

    public static harness_session byId(String id) { return id == null ? null : active.get(id); }

    public static harness_session latestFor(File projectRoot) {
        harness_session best = null;
        for (harness_session s : active.values()) {
            if (!samePath(s.projectRoot, projectRoot)) continue;
            if (best == null || s.startedAtMs > best.startedAtMs) best = s;
        }
        if (best != null) harness_logger.debug("hub: latestFor " + safePath(projectRoot) + " -> " + best.id.substring(0,8) + " state=" + best.getState());
        else harness_logger.debug("hub: latestFor " + safePath(projectRoot) + " -> none");
        return best;
    }

    private static boolean samePath(File a, File b) {
        if (a == null || b == null) return a == b;
        try {
            String ca = a.getCanonicalPath();
            String cb = b.getCanonicalPath();
            boolean isWin = System.getProperty("os.name").toLowerCase().contains("win");
            if (isWin) return ca.equalsIgnoreCase(cb);
            return ca.equals(cb);
        } catch (Exception e) { return a.getAbsolutePath().equals(b.getAbsolutePath()); }
    }

    private static String safePath(File f){ return f==null?"(null)":f.getAbsolutePath(); }

    public static void submit(harness_session session, String prompt, String apiKey, String baseUrl) {
        ensureExecutor();
        harness_logger.info("hub: submit session=" + session.id.substring(0,8) + " prompt=" + (prompt==null?0:prompt.length()) + " chars");
        executor.execute(() -> {
            try { session.run(prompt, apiKey, baseUrl); } catch (Exception e) { harness_logger.error("hub: session run threw", e); }
        });
    }

    public static boolean hasRunning() {
        for (harness_session s : active.values()) {
            harness_session.State st = s.getState();
            if (st == harness_session.State.THINKING || st == harness_session.State.TOOL_EXEC || st == harness_session.State.WAITING_MODEL) return true;
        }
        return false;
    }

    private static synchronized void ensureExecutor() {
        if (executor == null || executor.isShutdown() || (executor instanceof ThreadPoolExecutor && ((ThreadPoolExecutor)executor).isTerminated())) {
            // 3 threads allows per-project parallelism while bounding concurrency; cached tasks queue unbounded but limited by session count
            executor = new ThreadPoolExecutor(2, 4, 60L, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
                Thread t = new Thread(r, "owlcat-worker-" + System.nanoTime());
                t.setDaemon(true);
                return t;
            });
            ((ThreadPoolExecutor)executor).allowCoreThreadTimeOut(true);
            harness_logger.info("hub: executor (re)created core=2 max=4");
        }
    }

    private static synchronized void ensurePruner() {
        if (pruner == null || pruner.isShutdown()) {
            pruner = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "owlcat-pruner"); t.setDaemon(true); return t; });
            pruner.scheduleWithFixedDelay(() -> {
                try { prune(); } catch (Exception e) { harness_logger.warn("hub: prune scheduled failed " + e.getMessage()); }
            }, 30, 30, TimeUnit.MINUTES);
            harness_logger.debug("hub: pruner scheduled every 30m");
        }
    }

    private static void prune() {
        long cutoff = System.currentTimeMillis() - PRUNE_HOURS * 60L * 60 * 1000;
        int before = active.size();
        Iterator<Map.Entry<String, harness_session>> it = active.entrySet().iterator();
        int removed = 0;
        while (it.hasNext()) {
            harness_session s = it.next().getValue();
            switch (s.getState()) {
                case DONE: case ERROR: case CANCELLED: if (s.startedAtMs < cutoff) { it.remove(); removed++; } break;
                default: break;
            }
        }
        if (removed > 0) harness_logger.info("hub: prune removed " + removed + " sessions (before=" + before + " after=" + active.size() + ")");
    }

    private static void pruneAggressive() {
        // remove oldest DONE/ERROR/CANCELLED even if not expired when over capacity
        long now = System.currentTimeMillis();
        active.entrySet().removeIf(e -> {
            harness_session s = e.getValue();
            boolean old = (now - s.startedAtMs) > 30 * 60 * 1000;
            return old && (s.getState() == harness_session.State.DONE || s.getState() == harness_session.State.ERROR || s.getState() == harness_session.State.CANCELLED);
        });
    }
}
