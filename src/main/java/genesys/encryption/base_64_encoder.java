package genesys.encryption;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;


public class base_64_encoder {

    private static SecretKeySpec secretKey;

    private static byte[] key;

    private static final String ALGORITHM = "AES";

    public static void prepareSecreteKey(String myKey) {
        MessageDigest sha = null;
        try {
            key = myKey.getBytes(StandardCharsets.UTF_8);
            sha = MessageDigest.getInstance("SHA-1");
            key = sha.digest(key);
            key = Arrays.copyOf(key, 16);
            secretKey = new SecretKeySpec(key, ALGORITHM);
        } catch (NoSuchAlgorithmException e) {
            e.printStackTrace();
        }
    }

    ///

    public static String encrypt(String strToEncrypt, String secret) {
        try {
            prepareSecreteKey(secret);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey);
            return Base64.getEncoder().encodeToString(cipher.doFinal(strToEncrypt.getBytes("UTF-8")));
        } catch (Exception e) {
            System.out.println("Error while encrypting: " + e.toString());
        }
        return null;
    }

    public static String decrypt(String strToDecrypt, String secret) {
        try {
            prepareSecreteKey(secret);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, secretKey);
            return new String(cipher.doFinal(Base64.getDecoder().decode(strToDecrypt)));
        } catch (Exception e) {
            System.out.println("Error while decrypting: " + e.toString());
        }
        return null;
    }

    ///

    public static String xor_encode(String to_xor, String key) {
        StringBuilder xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx = new StringBuilder();
        for(int xxxxxxxxxxxxxxxxxxxxxxxxxxx = 0; xxxxxxxxxxxxxxxxxxxxxxxxxxx < to_xor.length(); xxxxxxxxxxxxxxxxxxxxxxxxxxx++)
            xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx.append((char)(to_xor.charAt(xxxxxxxxxxxxxxxxxxxxxxxxxxx) ^ key.charAt(xxxxxxxxxxxxxxxxxxxxxxxxxxx % (key.length()))));
        return(xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx.toString());
    }

    ///

    public static String decode_bs64(String context){
        // Getting MIME decoder
        Base64.Decoder decoder = Base64.getMimeDecoder();
        // Decoding MIME encoded message
        String dStr = new String(decoder.decode(context));
//        System.out.println("Decoded message: "+dStr);
        return dStr;
    }

    public static String encode_bs64(String context){
        // Getting MIME encoder
        Base64.Encoder encoder = Base64.getMimeEncoder();
        String eStr = encoder.encodeToString(context.getBytes());
        //System.out.println("Encoded MIME message: "+eStr);
        return eStr;
    }

}
