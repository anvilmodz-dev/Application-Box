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

/** Encrypted API key vault (AES-GCM). Shared by OwlCat chat, AI settings and OwlCat Video. */
public final class owlcat_key_vault {
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_LEN = 12;
    private static final int SALT_LEN_LEGACY = 4;
    private static final byte[] XOR_KEY_LEGACY = "ColdHandVaultKey".getBytes(StandardCharsets.UTF_8);
    private static final String VAULT_FILE = owlcat_constants.VAULT_FILE;
    /**
     * Root-level vault file used by earlier releases. It stays readable as a
     * read-only fallback so values sealed with it remain usable.
     */
    private static final String LEGACY_VAULT_FILE = "harness_vault.key";
    private static volatile SecretKeySpec CACHED_KEY;
    private static volatile SecretKeySpec CACHED_LEGACY_KEY;
    private static volatile boolean legacyKeyProbed;
    private static final Object LOCK = new Object();
    private owlcat_key_vault() { throw new AssertionError("no instances"); }

    private static SecretKeySpec vaultKey() {
        SecretKeySpec cached = CACHED_KEY;
        if (cached != null) return cached;
        synchronized (LOCK) {
            if (CACHED_KEY != null) return CACHED_KEY;
            try {
                File kf = new File(local_storage.get_owlcat_dir(), VAULT_FILE);
                if (kf.isFile()) {
                    try {
                        byte[] raw = Files.readAllBytes(kf.toPath());
                        String s = new String(raw, StandardCharsets.UTF_8).trim();
                        if (!s.isEmpty()) {
                            byte[] decoded = Base64.getDecoder().decode(s);
                            if (decoded.length == 32) {
                                SecretKeySpec k = new SecretKeySpec(decoded, "AES");
                                CACHED_KEY = k;
                                owlcat_logger.debug("vault: loaded existing key " + kf.getAbsolutePath());
                                return k;
                            } else {
                                owlcat_logger.warn("vault: key file has wrong length " + decoded.length + " - regenerating");
                            }
                        }
                    } catch (Exception readEx) {
                        owlcat_logger.warn("vault: failed to read key file, regenerating: " + readEx.getMessage());
                    }
                }
                byte[] key = new byte[32];
                new SecureRandom().nextBytes(key);
                File parent = kf.getParentFile();
                if (parent != null) parent.mkdirs();
                File tmp = new File(kf.getParentFile(), VAULT_FILE + ".tmp");
                Files.writeString(tmp.toPath(), Base64.getEncoder().encodeToString(key), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp.toPath(), kf.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException am) {
                    Files.move(tmp.toPath(), kf.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                try {
                    java.nio.file.attribute.PosixFileAttributeView v = Files.getFileAttributeView(kf.toPath(), java.nio.file.attribute.PosixFileAttributeView.class);
                    if (v != null) v.setPermissions(java.util.EnumSet.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ, java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
                } catch (Exception ignore) {}
                try { kf.setReadable(false, false); kf.setReadable(true, true); kf.setWritable(false, false); kf.setWritable(true, true); } catch (Exception ignore) {}
                SecretKeySpec k = new SecretKeySpec(key, "AES");
                CACHED_KEY = k;
                owlcat_logger.result("vault: generated new 256-bit key at " + kf.getAbsolutePath());
                return k;
            } catch (Exception e) {
                owlcat_logger.error("vault: vaultKey generation failed", e);
                SecretKeySpec ephemeral = CACHED_KEY;
                if (ephemeral != null) return ephemeral;
                byte[] rnd = new byte[32];
                new SecureRandom().nextBytes(rnd);
                SecretKeySpec ek = new SecretKeySpec(rnd, "AES");
                CACHED_KEY = ek;
                owlcat_logger.warn("vault: using ephemeral in-memory key (keys will not survive restart)");
                return ek;
            }
        }
    }

    public static String seal(String plain) {
        if (plain == null) plain = "";
        try {
            SecretKeySpec key = vaultKey();
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            byte[] iv = new byte[IV_LEN];
            new SecureRandom().nextBytes(iv);
            c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[IV_LEN + ct.length];
            System.arraycopy(iv, 0, out, 0, IV_LEN);
            System.arraycopy(ct, 0, out, IV_LEN, ct.length);
            String b64 = Base64.getEncoder().encodeToString(out);
            owlcat_logger.debug("vault: sealed " + plain.length() + " chars -> " + b64.length() + " b64");
            return b64;
        } catch (Exception e) {
            owlcat_logger.error("vault: seal failed", e);
            return "";
        }
    }

    public static String unseal(String blob) {
        if (blob == null || blob.isEmpty()) return "";
        try {
            if (blob.startsWith("X1:")) {
                owlcat_logger.warn("vault: decoding legacy X1 blob (migrate to GCM on next save)");
                byte[] all = Base64.getDecoder().decode(blob.substring(3));
                if (all.length <= SALT_LEN_LEGACY) return "";
                byte[] salt = Arrays.copyOf(all, SALT_LEN_LEGACY);
                byte[] body = Arrays.copyOfRange(all, SALT_LEN_LEGACY, all.length);
                return new String(xorBytesLegacy(body, salt), StandardCharsets.UTF_8);
            }
            byte[] all = Base64.getDecoder().decode(blob);
            if (all.length <= IV_LEN) return "";
            byte[] iv = new byte[IV_LEN];
            System.arraycopy(all, 0, iv, 0, IV_LEN);
            byte[] ct = new byte[all.length - IV_LEN];
            System.arraycopy(all, IV_LEN, ct, 0, ct.length);
            try {
                return decrypt(all, ct, iv, vaultKey());
            } catch (Exception primaryFailure) {
                SecretKeySpec legacy = legacyVaultKey();
                if (legacy == null) throw primaryFailure;
                String plain = decrypt(all, ct, iv, legacy);
                owlcat_logger.warn("vault: value sealed with the legacy vault key - re-save re-encrypts it");
                return plain;
            }
        } catch (Exception e) {
            owlcat_logger.error("vault: unseal failed", e);
            return "";
        }
    }

    private static String decrypt(byte[] all, byte[] ct, byte[] iv, SecretKeySpec key) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
        String plain = new String(c.doFinal(ct), StandardCharsets.UTF_8);
        owlcat_logger.debug("vault: unsealed " + all.length + " bytes -> " + plain.length() + " chars");
        return plain;
    }

    /** Read-only access to the root-level vault key, used when migrating old values. */
    private static SecretKeySpec legacyVaultKey() {
        if (legacyKeyProbed) return CACHED_LEGACY_KEY;
        synchronized (LOCK) {
            if (legacyKeyProbed) return CACHED_LEGACY_KEY;
            try {
                File kf = new File(local_storage.get_environment_dir(), LEGACY_VAULT_FILE);
                if (!kf.isFile()) return null;
                byte[] decoded = Base64.getDecoder().decode(new String(Files.readAllBytes(kf.toPath()), StandardCharsets.UTF_8).trim());
                if (decoded.length == 32) {
                    CACHED_LEGACY_KEY = new SecretKeySpec(decoded, "AES");
                    owlcat_logger.debug("vault: legacy key found at " + kf.getAbsolutePath());
                }
            } catch (Exception e) {
                owlcat_logger.debug("vault: legacy key unavailable - " + e.getMessage());
            } finally {
                legacyKeyProbed = true;
            }
            return CACHED_LEGACY_KEY;
        }
    }

    private static byte[] xorBytesLegacy(byte[] in, byte[] salt) {
        byte[] out = new byte[in.length];
        for (int i = 0; i < in.length; i++) {
            out[i] = (byte) (in[i] ^ XOR_KEY_LEGACY[i % XOR_KEY_LEGACY.length] ^ salt[i % salt.length]);
        }
        return out;
    }
}
