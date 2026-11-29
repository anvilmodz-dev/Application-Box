package genesys.memory;

import java.io.*;
import java.util.HashMap;
import javax.swing.JCheckBox;
import javax.swing.Timer;

public class cache {

    private final HashMap<String, String> cache;
    private final File cacheFile;
    private Timer flushTimer; // debounce timer - non-null only while a flush is pending

    // Constructor with a specified cache file
    public cache(String cacheFileName) {
        this.cacheFile = new File(cacheFileName);
        this.cache = loadCacheFromFile();
    }

    // Save a string to the cache (debounced - flushes to disk after 1s of inactivity)
    public void write_to_cache(String key, String value) {
        if (key == null || value == null) {
            throw new IllegalArgumentException("Key and value cannot be null");
        }
        cache.put(key, value);
        debouncedFlush();
    }

    // Retrieve a string from the cache
    public String read_from_cache(String key) {
        return cache.get(key);
    }

    // Check if a key exists in the cache
    public boolean existsInCache(String key) {
        return cache.containsKey(key);
    }

    // Sorted snapshot of all keys (for settings/cache inspection UI)
    public synchronized java.util.List<String> keys() {
        java.util.List<String> out = new java.util.ArrayList<>(cache.keySet());
        java.util.Collections.sort(out, String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    // Remove a single key (for settings/cache inspection UI)
    public synchronized boolean remove(String key) {
        if (key == null || !cache.containsKey(key)) return false;
        cache.remove(key);
        saveCacheToFile();
        return true;
    }

    // Save a checkbox state to cache with "chk_" prefix
    public void saveCheckbox(String key, JCheckBox cb) {
        write_to_cache("chk_" + key, String.valueOf(cb.isSelected()));
    }

    // Load a checkbox state from cache with "chk_" prefix
    public boolean loadCheckbox(String key, boolean defaultVal) {
        String val = read_from_cache("chk_" + key);
        return (val != null) ? Boolean.parseBoolean(val) : defaultVal;
    }

    // Clear the cache
    public void clearCache() {
        cache.clear();
        saveCacheToFile();
    }

    private void debouncedFlush() {
        if (flushTimer != null && flushTimer.isRunning()) {
            flushTimer.restart();
        } else {
            flushTimer = new Timer(1000, e -> saveCacheToFile());
            flushTimer.setRepeats(false);
            flushTimer.start();
        }
    }

    // Get the size of the cache
    public int cacheSize() {
        return cache.size();
    }

    // Print the entire cache (for debugging purposes)
    public void printCache() {
        System.out.println("Cache contents:");
        cache.forEach((key, value) -> System.out.println(key + " -> " + value));
    }

    // Load the cache from the file
    @SuppressWarnings("unchecked")
    private HashMap<String, String> loadCacheFromFile() {
        if (!cacheFile.exists()) {
            return new HashMap<>();
        }

        try (ObjectInputStream ois = new ObjectInputStream(new FileInputStream(cacheFile))) {
            return (HashMap<String, String>) ois.readObject();
        } catch (IOException | ClassNotFoundException e) {
            System.err.println("Failed to load cache: " + e.getMessage());
            return new HashMap<>();
        }
    }

    /** Writes every pending change to disk immediately (used for values that must survive a quick exit). */
    public synchronized void flush() {
        if (flushTimer != null && flushTimer.isRunning()) {
            flushTimer.stop();
            flushTimer = null;
        }
        saveCacheToFile();
    }

    // Save the cache to the file
    private void saveCacheToFile() {
        try (ObjectOutputStream oos = new ObjectOutputStream(new FileOutputStream(cacheFile))) {
            oos.writeObject(cache);
        } catch (IOException e) {
            System.err.println("Failed to save cache: " + e.getMessage());
        }
    }
}

