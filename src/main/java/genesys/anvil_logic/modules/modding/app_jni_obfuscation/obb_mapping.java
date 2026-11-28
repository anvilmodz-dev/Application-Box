package genesys.anvil_logic.modules.modding.app_jni_obfuscation;

import java.io.*;
import java.util.*;

public class obb_mapping {

    // Load ProGuard dictionary from file
    public static List<String> loadProGuardDictionary(String dictionaryPath) throws IOException {
        List<String> dictionary = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new FileReader(dictionaryPath));
        String line;
        while ((line = reader.readLine()) != null) {
            dictionary.add(line.trim());
        }
        reader.close();
        return dictionary;
    }

    // Generate unique obfuscation map from method names and dictionary words
    public static Map<String, String> generateObfuscationMap(Set<String> methodNames, List<String> dictionary) {
        if (dictionary.size() < methodNames.size()) {
            throw new IllegalArgumentException("Dictionary does not contain enough unique words.");
        }
        Map<String, String> map = new HashMap<>();
        Iterator<String> dictIterator = dictionary.iterator();
        for (String methodName : methodNames) {
            map.put(methodName, dictIterator.next());
        }
        return map;
    }

    // Save generated obfuscation map to file
    public static void saveObfuscationMap(Map<String, String> map, String filePath) throws IOException {
        BufferedWriter writer = new BufferedWriter(new FileWriter(filePath));
        for (Map.Entry<String, String> entry : map.entrySet()) {
            writer.write(entry.getKey() + " -> " + entry.getValue());
            writer.newLine();
        }
        writer.close();
    }

    // Load mapping (generated map) from file
    public static Map<String, String> loadProGuardMapping(String mappingPath) throws IOException {
        Map<String, String> mapping = new HashMap<>();
        BufferedReader reader = new BufferedReader(new FileReader(mappingPath));
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.contains(" -> ")) {
                String[] parts = line.split(" -> ");
                mapping.put(parts[0].trim(), parts[1].trim());
            }
        }
        reader.close();
        return mapping;
    }

    // Reverse mapping (for deobfuscation)
    public static Map<String, String> reverseMap(Map<String, String> originalMap) {
        Map<String, String> reversedMap = new HashMap<>();
        for (Map.Entry<String, String> entry : originalMap.entrySet()) {
            reversedMap.put(entry.getValue(), entry.getKey());
        }
        return reversedMap;
    }

}
