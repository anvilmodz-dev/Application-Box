package genesys.tools;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.formdev.flatlaf.FlatLaf;
import javazoom.jl.player.Player;

import javax.swing.*;

import static spawner.flatlaf.colors.flatlaf_themes;
import static spawner.main_frame.appendToLog;

public class utility_tools {

    private static final char[] BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz".toCharArray();

    //////////////////////////////////////////
    ///
    ///
    ///

    /** The theme used before the user picks one: Hiberbee Dark. */
    public static UIManager.LookAndFeelInfo defaultTheme() {
        for (UIManager.LookAndFeelInfo cand : flatlaf_themes) {
            if (cand.getName().toLowerCase(java.util.Locale.ROOT).contains("hiberbee")) return cand;
        }
        return flatlaf_themes[0];
    }

    public static void cycle_flatlaf_theme() {

        try {

            UIManager.LookAndFeelInfo info = defaultTheme();
            boolean migrated = false;
            try {
                if (spawner.main_frame.cacheManager != null) {
                    // One-time switch of previously-defaulted installs to Hiberbee Dark.
                    migrated = "1".equals(spawner.main_frame.cacheManager.read_from_cache("ui_default_theme_v2"));
                    if (!migrated) {
                        spawner.main_frame.cacheManager.write_to_cache("ui_theme", info.getClassName());
                        spawner.main_frame.cacheManager.write_to_cache("ui_default_theme_v2", "1");
                        spawner.main_frame.cacheManager.flush();
                    } else {
                        String savedClass = spawner.main_frame.cacheManager.read_from_cache("ui_theme");
                        if (savedClass != null && !savedClass.trim().isEmpty()) {
                            for (UIManager.LookAndFeelInfo cand : flatlaf_themes) {
                                if (cand.getClassName().equals(savedClass.trim())) { info = cand; break; }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {}

            UIManager.setLookAndFeel(info.getClassName());

            FlatLaf.updateUI();
            System.out.println("Theme changed to: " + info.getName());

        } catch (Exception ex) {
            System.err.println("Theme load error: " + ex);
        }
    }

    public static String getRandomTip() {
        String[] tips = {
                "Ctrl+M toggles panel visibility - hide what you don't need.",
                "Ctrl+X kills runaway processes instantly.",
                "Drag & drop APKs straight into input fields.",
                "Express Injection watches a folder and auto-injects fresh APKs.",
                "ADB Explorer needs an authorized device - check USB debugging.",
                "Grok AI can generate & execute batch scripts with [batch].",
                "Split the divider to give logs more room when inspecting.",
                "Telemetry is optional - the app works fully offline.",
                "Use # to ask the AI console anything about modding, ADB, or reverse engineering.",
                "SmaliScanner hunts strings across decompiled APKs in seconds.",
                "Inject smali + JNI into multiple targets at once from the Injection Module.",
                "Compiled APKs live in ApkBox_Environment/Compiled/ - check there first.",
                "Zipalign + apksigner run automatically on rebuild.",
                "SCREEN SHARE in the top bar mirrors any connected device with scrcpy.",
                "TASKS in the top bar shows every running tool and lets you end or restart it.",
                "CREDITS in the top bar lists every open-source project this kit is built on.",
                "IL2CPP: Use Il2CppDumper to dump global-metadata.dat, then patch libil2cpp.so with a hex editor.",
                "IL2CPP: Frida-il2cpp-bridge lets you hook Unity methods at runtime without touching the binary.",
                "IL2CPP: global-metadata.dat header should be 0xAF0B1BC1 - if not, it's likely encrypted.",
                "IL2CPP: Search for float comparison patterns in libil2cpp.so to find GodMode or speed hack offsets.",
                "Smali: Use 'return-void' or 'const/4 v0, 0x0' then 'return v0' to no-op license/ad checks.",
                "Smali: Always back up original smali files before patching - one wrong byte breaks the APK.",
                "Smali: Look for 'invoke-super' calls to trace activity lifecycle methods (onCreate, onResume).",
                "Java: ProGuard mapping files (.txt) can deobfuscate stack traces - keep them from each build.",
                "Java: Use jadx-gui for quick APK source browsing - it decompiles to readable Java code.",
                "Java: DexGuard obfuscation adds _init_XXX methods - strip them to reveal original strings.",
                "APKTool: Always decompile with '--no-res' for faster iteration if you only edit smali.",
                "APKTool: If recompile fails, check for duplicate resource IDs in values/public.xml.",
                "APKTool: Framework resources must be installed for some OEM APKs - 'apktool if framework-res.apk'.",
                "ADB: Use 'adb shell am start -n com.pkg/.Activity' to launch specific activities for testing.",
                "ADB: 'adb logcat | grep AndroidRuntime' filters crash logs for your app.",
                "Frida: Use '--no-pause' to resume the app immediately after injection.",
                "Frida: The 'frida-ps -Uai' flag shows only running Android apps with their PID.",
                "Frida: Spawn mode (-f) is required for hooking onCreate and early startup methods.",
                "Security: Always test modded APKs on a emulator or spare device first.",
                "Security: Play Integrity patch returns a static success - Google may update the check anytime.",
                "Security: Overlay permissions (SYSTEM_ALERT_WINDOW) trigger Play Protect warnings on install.",
                "Grok: Use '# question' for general AI chat about modding techniques.",
                "Grok: Use '[batch] instruction' to auto-generate and run Windows batch scripts.",
                "Grok: The OWLCAT RESEARCH button in the APK Tool panel analyzes the decompiled app for modding intel.",
                "Grok: When apktool fails, the AI console can fetch error solutions if internet is available.",
                "Tools: HxD (hex editor), Ghidra/IDA Pro for .so reverse engineering, dnSpy for .NET assemblies.",
                "Tools: APK Easy Tool, APK Editor Studio, and MT Manager are great companion tools for Windows.",
                "Tools: Use 'aapt2 dump badging app.apk' to get package name, version, and icon path from any APK."
        };
        return tips[new Random().nextInt(tips.length)];
    }

    /////////////////////

    public static String to_base62(BigInteger number) {
        StringBuilder result = new StringBuilder();
        BigInteger base = BigInteger.valueOf(62L);
        while (number.compareTo(BigInteger.ZERO) > 0) {
            BigInteger[] divmod = number.divideAndRemainder(base);
            number = divmod[0];
            result.append(BASE62[divmod[1].intValue()]);
        }
        return result.reverse().toString();
    }

    /////////////////////

    public static void logExecutionTime(long startNano) {
        long stopNano = System.nanoTime();
        long totalNs = stopNano - startNano;

        long minutes = TimeUnit.NANOSECONDS.toMinutes(totalNs);
        long seconds = TimeUnit.NANOSECONDS.toSeconds(totalNs) -
                TimeUnit.MINUTES.toSeconds(minutes);
        long millis  = TimeUnit.NANOSECONDS.toMillis(totalNs) -
                TimeUnit.SECONDS.toMillis(TimeUnit.NANOSECONDS.toSeconds(totalNs));

        appendToLog(String.format("Finished in: %d min, %d sec, %d ms", minutes, seconds, millis), "result");
    }

    public static void play_mp3_from_jar(String resource_path) {
        System.out.println("Resource location  : " + resource_path);

        try{

            new Thread(() -> {

                try (InputStream in = utility_tools.class.getResourceAsStream(resource_path)) {

                    if (in == null) {
                        System.err.println("Resource not found: " + resource_path);
                        try { java.awt.Toolkit.getDefaultToolkit().beep(); } catch (Exception ignored) {}
                        return;
                    }

                    Player player = new Player(in);
                    player.play();

                } catch (Exception e) {
                    System.out.println("Audio effect error  : " + e.getMessage());
                }

            }).start();

        } catch (Exception e) {
            throw new RuntimeException(e);
        }

    }

    /** Standard success chime used by every completed long-running action. */
    public static void play_success_sound() {
        if (!isSoundEnabled()) return;
        play_mp3_from_jar("/audio_files/ting_success.mp3");
    }

    /** Error sound - distinct from the success ding. */
    public static void play_error_sound() {
        if (!isSoundEnabled()) return;
        play_mp3_from_jar("/audio_files/ting_error.mp3");
    }

    /** ADB device connected sound. */
    public static void play_adb_connect_sound() {
        if (!isSoundEnabled()) return;
        play_mp3_from_jar("/audio_files/adb_connect.mp3");
    }

    /** scrcpy screen-share connected sound. */
    public static void play_scrcpy_connect_sound() {
        if (!isSoundEnabled()) return;
        play_mp3_from_jar("/audio_files/scrcpy_connect.mp3");
    }

    /** Critical heap reached sound. */
    public static void play_critical_heap_sound() {
        if (!isSoundEnabled()) return;
        play_mp3_from_jar("/audio_files/critical_heap.mp3");
    }

    /** True when the user has not disabled sound effects in Settings. */
    public static boolean isSoundEnabled() {
        try {
            return spawner.main_frame.cacheManager == null
                    || "true".equalsIgnoreCase(spawner.main_frame.cacheManager.read_from_cache("sound_enabled"));
        } catch (Exception e) {
            return true;
        }
    }

    /** True when animations are enabled in Settings (on by default). */
    public static boolean areAnimationsEnabled() {
        try {
            if (spawner.main_frame.cacheManager == null) return true;
            String v = spawner.main_frame.cacheManager.read_from_cache("animations_enabled");
            return v == null || v.trim().isEmpty() || "true".equalsIgnoreCase(v.trim());
        } catch (Exception e) {
            return true;
        }
    }

    /** Opens a URL in the system browser (cross-platform, no exceptions escape). */
    public static void open_in_browser(String url) {
        if (url == null || url.trim().isEmpty()) return;
        try {
            java.awt.Desktop desktop = java.awt.Desktop.isDesktopSupported() ? java.awt.Desktop.getDesktop() : null;
            if (desktop != null && desktop.isSupported(java.awt.Desktop.Action.BROWSE)) {
                desktop.browse(new java.net.URI(url.trim()));
            } else if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url.trim()).start();
            } else {
                new ProcessBuilder("xdg-open", url.trim()).start();
            }
        } catch (Exception e) {
            System.err.println("Cannot open browser: " + e.getMessage());
        }
    }

    /////////////////////

    public static Map<String, String> parseKeyValuePairs(String input) {
        Map<String, String> keyValueMap = new HashMap<>();

        // Define a regular expression pattern
        Pattern pattern = Pattern.compile("(\\w+)=\"([^\"]*)\"");

        // Create a matcher for the input string
        Matcher matcher = pattern.matcher(input);

        // Find and store key-value pairs
        while (matcher.find()) {
            String key = matcher.group(1);
            String value = matcher.group(2);
            keyValueMap.put(key, value);
        }

        return keyValueMap;
    }
    public static String getValueByKey(Map<String, String> keyValueMap, String key) {
        return keyValueMap.get(key);
    }
    public static String removeLineSeparators(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        return input.replaceAll("[\\r\\n]+", "");
    }
    public static String trimKeyValues(Map<String, String> keyValueMap, int trimLength) {
        StringBuilder result = new StringBuilder();

        for (Map.Entry<String, String> entry : keyValueMap.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();

            // Trim only the value associated with the key "Key"
            if ("Key".equals(key)) {
                value = value.substring(0, Math.min(trimLength, value.length()));
            }

            result.append(key).append("=\"").append(value).append("\" ");
        }

        return result.toString().trim();
    }

    /////////////////////

    public static void validateXml(String xml) {
        Stack<String> stack = new Stack<>();
        boolean valid = true;  // set to false if malformation is found
        StringBuilder malformation = new StringBuilder();  // store the malformation message

        // Iterate through the XML string, character by character
        for (int i = 0; i < xml.length(); i++) {
            char c = xml.charAt(i);

            if (c == '<') {
                // Check if this is an opening or closing tag
                int j = i + 1;
                if (xml.charAt(j) == '/') {
                    // Closing tag
                    StringBuilder sb = new StringBuilder();
                    j++;
                    while (xml.charAt(j) != '>') {
                        sb.append(xml.charAt(j));
                        j++;
                    }
                    String tagName = sb.toString();
                    if (stack.isEmpty()) {
                        malformation.append("Unmatched closing tag: " + tagName + "\n");
                        valid = false;
                    } else {
                        String openTag = stack.pop();
                        if (!openTag.equals(tagName)) {
                            malformation.append("Mismatched tags: " + openTag + " and " + tagName + "\n");
                            valid = false;
                        }
                    }
                } else {
                    // Opening tag
                    StringBuilder sb = new StringBuilder();
                    while (xml.charAt(j) != '>') {
                        sb.append(xml.charAt(j));
                        j++;
                    }
                    String tagName = sb.toString();
                    stack.push(tagName);
                }
            }
        }

        // Check if there are any unclosed tags
        if (!stack.isEmpty()) {
            malformation.append("Unclosed tags: ");
            while (!stack.isEmpty()) {
                malformation.append(stack.pop() + " ");
            }
            valid = false;
        }

        // Print the result
        if (valid) {
            System.out.println("XML is valid");
        } else {
            System.out.println("XML is invalid:\n" + malformation);
        }
    }
    public static String capitalizeFirstLetter(String word) {
        if (word == null || word.isEmpty()) {
            return word; // Return unchanged if the word is null or empty
        }

        // Capitalize the first letter and append the rest of the word
        return Character.toUpperCase(word.charAt(0)) + word.substring(1);
    }
    public static String getTimeFromTimestamp(long timestamp) {
        Date date = new Date(timestamp * 1000);  // Convert to milliseconds
        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss");  // Define the desired time format
        return sdf.format(date);  // Format the date to obtain the time
    }
    public static String generate_nested_tags(int count ,String item) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            sb.append("<"+item+">");
        }
        for (int i = 0; i < count; i++) {
            sb.append("</"+item+">");
        }
        return sb.toString();
    }
    public static String calculate_dex_sha(String filePath) throws NoSuchAlgorithmException, IOException {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[8192];
        int bytesRead;

        try (FileInputStream fis = new FileInputStream(filePath)) {
            while ((bytesRead = fis.read(buffer)) != -1) {
                md.update(buffer, 0, bytesRead);
            }
        }

        byte[] digest = md.digest();
        StringBuilder hexString = new StringBuilder();

        for (byte b : digest) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) hexString.append('0');
            hexString.append(hex);
        }

        System.out.println("Sha : "+hexString);
        return hexString.toString();
    }

    /////////////////////

    public static String decode_bs64(String context){
        System.out.println("Attempting to decode ....");

        // Getting MIME decoder
        Base64.Decoder decoder = Base64.getMimeDecoder();
        // Decoding MIME encoded message
        String dStr = new String(decoder.decode(context));
        System.out.println("Decoder : "+dStr);

        return dStr;
    }
    public static String encode_bs64(String context){
        System.out.println("Attempting to encode ....");

        // Getting MIME encoder
        Base64.Encoder encoder = Base64.getMimeEncoder();
        String eStr = encoder.encodeToString(context.getBytes());
        return eStr;
    }

    /////////////////////

    public static String generate_lag_spam(){
        int a = 0;
        int b = 511;

        StringBuilder str = new StringBuilder();
        while(a < b){
            str.append("L337");
            a++;
        }
        str.append("13++");
        String generated = str.toString();
        return generated;
    }
    public static String get_long(int size) {
        String str = "";
        Random obfuscation_string = new Random();
        while (str.length() < size) {
            int i = obfuscation_string.nextInt("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz1234567890".length());
            str = str + "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz1234567890".charAt(i);
        }
        return str+"\u202E\u0020";
    }
    public static String stanza_escape (String stanza){

        StringBuilder str = new StringBuilder();
        str.append(
                stanza.replaceAll(">","&gt;").replaceAll("<","&lt;").replaceAll("</","&lt;/")
        );
        System.out.println("Product -> "+ str.toString());
        return str.toString();
    }
    public static String white_space_generator(){
        int a = 0;
        int b = 1544;

        StringBuilder str = new StringBuilder();
        while(a < b){
            str.append("\u0020\u202E");
            a++;
        }
        String generated = str.toString();
        return generated;
    }

    /////////////////////

    public static String getTime() { return new SimpleDateFormat("yyyy.MM.dd G 'at' HH:mm:ss z").format(new Date());}
    public static String get_random_uuid() {
        return UUID.randomUUID().toString();
    }
    public static String get_unix_time() {
        return String.valueOf(System.currentTimeMillis());
    }
    public static String generateNewDeviceID() {
        StringBuilder stringBuilder = new StringBuilder();
        Random random = new Random();
        for (int i = 0; i < 16; i++)
            stringBuilder.append("12ab345cd67890ef".charAt(random.nextInt("12ab345cd67890ef".length())));
        return stringBuilder.toString();
    }

    /////////////////////

    public static boolean onlyAlphabets(String str) {

        int n = str.length();

        // Return false if the string
        // has empty or null
        if (str == null || str == "") {
            return false;
        }

        // Traverse the string from
        // start to end
        for (int i = 0; i < n; i++) {
            // Check if the specified
            // character is not a letter then
            // return false,
            // else return true
            if (!Character
                    .isLetter(str.charAt(i))) {
                return false;
            }
        }
        return true;
    }
    public static String randomString(int len){
        final String AB = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
        SecureRandom rnd = new SecureRandom();

        StringBuilder sb = new StringBuilder(len);
        for(int i = 0; i < len; i++)
            sb.append(AB.charAt(rnd.nextInt(AB.length())));
        return sb.toString();

    }

    /////////////////////

    public static String vilp_xor_crypt(String xxxxxxxxxxxxxxxxxxxxxxxxxx, String xxxxxxxxxxxxxxxxx) {
        StringBuilder xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx = new StringBuilder();
        for(int xxxxxxxxxxxxxxxxxxxxxxxxxxx = 0; xxxxxxxxxxxxxxxxxxxxxxxxxxx < xxxxxxxxxxxxxxxxxxxxxxxxxx.length(); xxxxxxxxxxxxxxxxxxxxxxxxxxx++)
            xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx.append((char)(xxxxxxxxxxxxxxxxxxxxxxxxxx.charAt(xxxxxxxxxxxxxxxxxxxxxxxxxxx) ^ xxxxxxxxxxxxxxxxx.charAt(xxxxxxxxxxxxxxxxxxxxxxxxxxx % (xxxxxxxxxxxxxxxxx.length()))));
        return(xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx.toString());
    }
    public static String custom_xor(String input,String key){
        StringBuilder c = new StringBuilder();

        while (key.length() < input.length()/2) {
            key += key;
        }

        for (int i=0;i<input.length();i+=2) {

            String hexValueString = input.substring(i, i+2);
            int value1 = Integer.parseInt(hexValueString, 16);
            int value2 = key.charAt(i/2);

            int xorValue = value1 ^ value2;

            c.append(Character.toString((char) xorValue));

        }
        return c.toString();

    }

    /////////////////////

    public static void print(String context){
        System.out.println(context);
    }

}

