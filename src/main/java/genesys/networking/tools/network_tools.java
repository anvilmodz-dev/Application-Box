package genesys.networking.tools;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import genesys.networking.discord.discord_rest_api;

import static genesys.constants.apk_box_version;
import static spawner.main_frame.cacheManager;

/**
 * Small networking helpers. Telemetry is strictly opt-in and anonymous:
 * no hostname, no machine id, no IP address is ever sent. When the user has
 * not enabled it in Settings nothing leaves the machine.
 */
public class network_tools {

    public static boolean is_internet_available() {
        ExecutorService exec = Executors.newSingleThreadExecutor();
        try {
            Future<Boolean> future = exec.submit(() -> {
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress("8.8.8.8", 53), 2000);
                    return true;
                } catch (IOException e) {
                    return false;
                }
            });
            return future.get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            return false;
        } finally {
            exec.shutdownNow();
        }
    }

    /** True only when the user explicitly enabled anonymous usage events. */
    public static boolean telemetryEnabled() {
        try {
            return cacheManager != null
                    && "true".equalsIgnoreCase(cacheManager.read_from_cache("telemetry_opt_in"));
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Sends an anonymous feature event when the user opted in. Never includes
     * machine identifiers - only the action label and app version.
     */
    public static void send_metric_data(String context) {
        if (!telemetryEnabled()) return;
        if (discord_rest_api.get() == null) return;
        try {
            String msg = "KIT event\nVERSION : " + apk_box_version + "\nACTION  : " + context;
            discord_rest_api.get().send_code_block(msg);
        } catch (Exception e) {
            System.err.println("Telemetry failed: " + e.getMessage());
        }
    }
}
