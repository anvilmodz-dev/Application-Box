package genesys.anvil_logic.modules.harness;

import genesys.memory.local_storage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class harness_key_vault {

    private static final int GCM_TAG_BITS = 128;
    private static final int IV_LEN = 12;
    // legacy support only - do not use for new seals
    private static final int SALT_LEN_LEGACY = 4;
    private static final byte[] XOR_KEY_LEGACY = "ColdHandVaultKey".getBytes(StandardCharsets.UTF_8);
    private static final String VAULT_FILE = "harness_vault.key";

    private static volatile SecretKeySpec CACHED_KEY;
    private static final Object LOCK = new Object();

    private harness_key_vault() { throw new AssertionError("no instances"); }

    private static SecretKeySpec vaultKey() {
        SecretKeySpec cached = CACHED_KEY;
        if (cached != null) return cached;
        synchronized (LOCK) {
            if (CACHED_KEY != null) return CACHED_KEY;
            try {
                File kf = new File(local_storage.get_default_path() + "ApkBox_Environment" + File.separator + VAULT_FILE);
                if (kf.isFile()) {
                    try {
                        byte[] raw = Files.readAllBytes(kf.toPath());
                        String s = new String(raw, StandardCharsets.UTF_8).trim();
                        if (!s.isEmpty()) {
                            byte[] decoded = Base64.getDecoder().decode(s);
                            if (decoded.length == 32) {
                                SecretKeySpec k = new SecretKeySpec(decoded, "AES");
                                CACHED_KEY = k;
                                harness_logger.debug("vault: loaded existing key " + kf.getAbsolutePath());
                                return k;
                            } else {
                                harness_logger.warn("vault: key file has wrong length " + decoded.length + " - regenerating");
                            }
                        }
                    } catch (Exception readEx) {
                        harness_logger.warn("vault: failed to read key file, regenerating: " + readEx.getMessage());
                    }
                }
                byte[] key = new byte[32];
                new SecureRandom().nextBytes(key);
                File parent = kf.getParentFile();
                if (parent != null) parent.mkdirs();
                // atomic write via temp file
                File tmp = new File(kf.getParentFile(), VAULT_FILE + ".tmp");
                Files.writeString(tmp.toPath(), Base64.getEncoder().encodeToString(key), StandardCharsets.UTF_8);
                try {
                    Files.move(tmp.toPath(), kf.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException am) {
                    Files.move(tmp.toPath(), kf.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                // best-effort restrict permissions (posix where available)
                try {
                    java.nio.file.attribute.PosixFileAttributeView v = Files.getFileAttributeView(kf.toPath(), java.nio.file.attribute.PosixFileAttributeView.class);
                    if (v != null) v.setPermissions(java.util.EnumSet.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ, java.nio.file.attribute.PosixFilePermission.OWNER_WRITE));
                } catch (Exception ignore) {}
                try { kf.setReadable(false, false); kf.setReadable(true, true); kf.setWritable(false, false); kf.setWritable(true, true); } catch (Exception ignore) {}
                SecretKeySpec k = new SecretKeySpec(key, "AES");
                CACHED_KEY = k;
                harness_logger.result("vault: generated new 256-bit key at " + kf.getAbsolutePath());
                return k;
            } catch (Exception e) {
                harness_logger.error("vault: vaultKey generation failed", e);
                // do NOT use deterministic fallback - keep ephemeral in-memory key so seal/unseal at least work for this session
                SecretKeySpec ephemeral = CACHED_KEY;
                if (ephemeral != null) return ephemeral;
                byte[] rnd = new byte[32];
                new SecureRandom().nextBytes(rnd);
                SecretKeySpec ek = new SecretKeySpec(rnd, "AES");
                CACHED_KEY = ek;
                harness_logger.warn("vault: using ephemeral in-memory key (keys will not survive restart) - fix filesystem permissions");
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
            harness_logger.debug("vault: sealed " + plain.length() + " chars -> " + b64.length() + " b64");
            return b64;
        } catch (Exception e) {
            harness_logger.error("vault: seal failed", e);
            return "";
        }
    }

    public static String unseal(String blob) {
        if (blob == null || blob.isEmpty()) return "";
        try {
            if (blob.startsWith("X1:")) {
                harness_logger.warn("vault: decoding legacy X1 blob (migrate to GCM on next save)");
                byte[] all = Base64.getDecoder().decode(blob.substring(3));
                if (all.length <= SALT_LEN_LEGACY) return "";
                byte[] salt = java.util.Arrays.copyOf(all, SALT_LEN_LEGACY);
                byte[] body = java.util.Arrays.copyOfRange(all, SALT_LEN_LEGACY, all.length);
                return new String(xorBytesLegacy(body, salt), StandardCharsets.UTF_8);
            }
            byte[] all = Base64.getDecoder().decode(blob);
            if (all.length <= IV_LEN) return "";
            byte[] iv = new byte[IV_LEN];
            System.arraycopy(all, 0, iv, 0, IV_LEN);
            byte[] ct = new byte[all.length - IV_LEN];
            System.arraycopy(all, IV_LEN, ct, 0, ct.length);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, vaultKey(), new GCMParameterSpec(GCM_TAG_BITS, iv));
            String plain = new String(c.doFinal(ct), StandardCharsets.UTF_8);
            harness_logger.debug("vault: unsealed " + blob.length() + " b64 -> " + plain.length() + " chars");
            return plain;
        } catch (Exception e) {
            harness_logger.error("vault: unseal failed", e);
            return "";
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
