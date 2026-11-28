package genesys.anvil_logic.modules.modding.app_jni_obfuscation;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class get_method_names {

    // Extract JNI method names from Java
    public static Set<String> extractJavaMethodNames(String javaContent) {
        Set<String> names = new HashSet<>();
        Matcher matcher = Pattern.compile("public\\s+static\\s+native\\s+\\w+\\s+(\\w+)\\s*\\(").matcher(javaContent);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    // Obfuscate JNI method names in Java code
    public static String obfuscateJavaMethods(String javaContent, Map<String, String> map) {
        Matcher matcher = Pattern.compile("public\\s+static\\s+native\\s+\\w+\\s+(\\w+)\\s*\\(").matcher(javaContent);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String methodName = matcher.group(1);
            if (map.containsKey(methodName)) {
                matcher.appendReplacement(sb, matcher.group(0).replace(methodName, map.get(methodName)));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    // Extract JNI method names from C++
    public static Set<String> extractCppMethodNames(String cppContent) {
        Set<String> names = new HashSet<>();
        Matcher matcher = Pattern.compile("JNIEXPORT\\s+\\w+\\s+JNICALL\\s+Java_([\\w\\d_$]+)_([\\w\\d_$]+)\\s*\\(").matcher(cppContent);
        while (matcher.find()) {
            names.add(matcher.group(2)); // Extract the method name (group 2)
        }
        return names;
    }

    // Obfuscate JNI method names in C++ code
    public static String obfuscateCppMethods(String cppContent, Map<String, String> map) {
        Matcher matcher = Pattern.compile("JNIEXPORT\\s+\\w+\\s+JNICALL\\s+Java_([\\w\\d_$]+)_([\\w\\d_$]+)\\s*\\(").matcher(cppContent);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String methodName = matcher.group(2); // Extract the method name (group 2)
            if (map.containsKey(methodName)) {
                matcher.appendReplacement(sb, matcher.group(0).replace(methodName, map.get(methodName)));
            }
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    public static void saveStringToFile(String content, String filePath) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(filePath)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

}