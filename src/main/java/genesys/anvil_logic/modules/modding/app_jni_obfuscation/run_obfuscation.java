package genesys.anvil_logic.modules.modding.app_jni_obfuscation;

import genesys.memory.cache;
import genesys.memory.local_storage;

import java.io.*;
import java.util.*;

import static genesys.memory.local_storage.selectDirectory;
import static genesys.anvil_logic.modules.modding.app_jni_obfuscation.obb_mapping.*;
import static genesys.anvil_logic.modules.modding.app_jni_obfuscation.get_method_names.*;

public class run_obfuscation {

    public static void obb_jni() throws IOException {

        cache cacheManager = new cache(local_storage.get_default_path()+"anv_obb_cache.dat");

        // Example usage
        String javaFilePath;
        String cppFilePath;
        String proguardMappingPath;

        // Save some strings to the cache
        javaFilePath = cacheManager.read_from_cache("target_source_java");
        if (javaFilePath == null){
            javaFilePath = String.valueOf(selectDirectory("Select jni .java native file"));
            cacheManager.write_to_cache("target_source_java",javaFilePath);
        }

        // Save some strings to the cache
        cppFilePath = cacheManager.read_from_cache("target_source_extern");
        if (cppFilePath == null){
            cppFilePath = String.valueOf(selectDirectory("Select jni .cpp extern file"));
            cacheManager.write_to_cache("target_source_extern",cppFilePath);
        }

        // Save some strings to the cache
        proguardMappingPath = cacheManager.read_from_cache("target_source_obb");
        if (proguardMappingPath == null){
            proguardMappingPath = String.valueOf(selectDirectory("Select obfuscation file"));
            cacheManager.write_to_cache("target_source_obb",proguardMappingPath);
        }

        // Obfuscate methods
        obfuscateMethods(javaFilePath, cppFilePath, proguardMappingPath);

    }

    public static void un_obb_jni() throws IOException {
        cache cacheManager = new cache(local_storage.get_default_path()+"anv_obb_cache.dat");

        // Example usage
        String javaFilePath;
        String cppFilePath;
        String proguardMappingPath;

        // Save some strings to the cache
        javaFilePath = cacheManager.read_from_cache("target_source_java");
        if (javaFilePath == null){
            javaFilePath = String.valueOf(selectDirectory("Select jni .java native file"));
            cacheManager.write_to_cache("target_source_java",javaFilePath);
        }

        // Save some strings to the cache
        cppFilePath = cacheManager.read_from_cache("target_source_extern");
        if (cppFilePath == null){
            cppFilePath = String.valueOf(selectDirectory("Select jni .cpp extern file"));
            cacheManager.write_to_cache("target_source_extern",cppFilePath);
        }


        // Save some strings to the cache
        proguardMappingPath = cacheManager.read_from_cache("target_source_obb");
        if (proguardMappingPath == null){
            proguardMappingPath = String.valueOf(selectDirectory("Select obfuscation file"));
            cacheManager.write_to_cache("target_source_obb",proguardMappingPath);
        }

        // Revert obfuscation
        revertObfuscation(javaFilePath, cppFilePath, proguardMappingPath);
    }

    ////////////////

    // Entry point to obfuscate JNI methods using a ProGuard dictionary
    public static void obfuscateMethods(String javaFilePath, String cppFilePath, String proguardDictionaryPath) throws IOException {

        String java_file_nem = getFileName(javaFilePath);
        String c_file_nem = getFileName(cppFilePath);

        System.out.println("----------------------");
        System.out.println("JAVA PATH       : " + javaFilePath);
        System.out.println("CPP PATH        : " + cppFilePath);
        System.out.println("DICTIONARY PATH : " + proguardDictionaryPath);
        System.out.println("----------------------");

        System.out.println("Java file name    : " + java_file_nem);
        System.out.println("C file name       : " + c_file_nem);

        // Load dictionary
        List<String> dictionary = loadProGuardDictionary(proguardDictionaryPath);

        // Read files
        String javaContent = local_storage.read(javaFilePath);
        String cppContent = local_storage.read(cppFilePath);

        // Extract method names
        Set<String> methodNames = new HashSet<>();
        methodNames.addAll(extractJavaMethodNames(javaContent));
        methodNames.addAll(extractCppMethodNames(cppContent));

        // Generate obfuscation map
        Map<String, String> obfuscationMap = generateObfuscationMap(methodNames, dictionary);

        // Obfuscate code
        String obfuscatedJavaContent = obfuscateJavaMethods(javaContent, obfuscationMap);
        String obfuscatedCppContent = obfuscateCppMethods(cppContent, obfuscationMap);

        // Save obfuscated code
        local_storage.write(javaFilePath.replace(java_file_nem,"new_"+java_file_nem), obfuscatedJavaContent);
        local_storage.write(cppFilePath.replace(c_file_nem,"new_"+c_file_nem), obfuscatedCppContent);

        // Save generated map to a file for reverse support
        saveObfuscationMap(obfuscationMap, proguardDictionaryPath + ".generated_map");

        System.out.println("Obfuscation complete.");
    }

    // Revert JNI methods back using the generated map
    public static void revertObfuscation(String javaFilePath, String cppFilePath, String generatedMapPath) throws IOException {

        System.out.println("----------------------");
        System.out.println("JAVA PATH       : " + javaFilePath);
        System.out.println("CPP PATH        : " + cppFilePath);
        System.out.println("MAP PATH        : " + generatedMapPath);
        System.out.println("----------------------");

        Map<String, String> obfuscationMap = loadProGuardMapping(generatedMapPath);
        Map<String, String> reversedMap = reverseMap(obfuscationMap);

        String javaContent = local_storage.read(javaFilePath);
        String cppContent = local_storage.read(cppFilePath);

        String revertedJavaContent = obfuscateJavaMethods(javaContent, reversedMap);
        String revertedCppContent = obfuscateCppMethods(cppContent, reversedMap);

        local_storage.write(javaFilePath, revertedJavaContent);
        local_storage.write(cppFilePath, revertedCppContent);

        System.out.println("Reversion complete.");
    }

    public static String getFileName(String filePath) {
        File file = new File(filePath);
        return file.getName();
    }

}