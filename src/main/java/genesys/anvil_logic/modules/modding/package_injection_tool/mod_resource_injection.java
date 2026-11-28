package genesys.anvil_logic.modules.modding.package_injection_tool;

import genesys.memory.cache;
import genesys.memory.local_storage;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;

import static genesys.memory.local_storage.selectDirectory;

public class mod_resource_injection {

    public static void quick_resource_migration() {

        try{

            cache cacheManager = new cache(local_storage.get_default_path()+"anv_resource_map_cache.dat");

            String anvil_resource_map;
            anvil_resource_map = cacheManager.read_from_cache("target_source");
            if (anvil_resource_map == null){
                anvil_resource_map = String.valueOf(selectDirectory("Select anvil resource map root directory"));
                cacheManager.write_to_cache("anvil_resource_map",anvil_resource_map);
            }

            String root_original_app = String.valueOf(selectDirectory("Select original decompiled apk root"));
            String root_target_app   = String.valueOf(selectDirectory("Select destination decompiled apk root"));

            ////////

            System.out.println("---------------------------------------------------------");
            System.out.println("Injecting anvil res/ layout drawable and menu ../...");

            move_resources(root_original_app,root_target_app,"layout");
            move_resources(root_original_app,root_target_app,"drawable");
            move_resources(root_original_app,root_target_app,"menu");

            ////////

            System.out.println("\n---------------------------------------------------------");
            System.out.println("Injecting anvil res/ values ../...");

            res_values_injector(root_target_app,"colors",   anvil_resource_map+"values");
            res_values_injector(root_target_app,"drawables",anvil_resource_map+"values");
            res_values_injector(root_target_app,"styles",   anvil_resource_map+"values");
            res_values_injector(root_target_app,"ids",      anvil_resource_map+"values");
            res_values_injector(root_target_app,"dimens",   anvil_resource_map+"values");
            res_values_injector(root_target_app,"strings",   anvil_resource_map+"values");

            ////////

            System.out.println("\n---------------------------------------------------------");
            System.out.println("Injecting res/ raw and fonts ../...");

            copyDirectory(Path.of(anvil_resource_map + "font"), Path.of(root_target_app + "\\res\\font"));
            copyDirectory(Path.of(anvil_resource_map + "raw"),   Path.of(root_target_app + "\\res\\raw"));

            ////////

            System.out.println("\n---------------------------------------------------------");
            System.out.println("Injecting apk icons ../...");

            moveImageResource(root_original_app, root_target_app);

            ////////

            System.out.println("\n---------------------------------------------------------");
            System.out.println("Finding all needed smali files for manual injection ../...");

            System.out.println("\nMod class scrape and injection success...you may now attach the smali :) ");

        }catch (Exception e){
            System.out.println("Migration error : "+e);
        }

    }



    public static void copyDirectory(Path sourceDir, Path targetDir) throws IOException {
        if (!Files.exists(sourceDir)) {
            throw new IllegalArgumentException("Source directory does not exist: " + sourceDir);
        }

        if (!Files.isDirectory(sourceDir)) {
            throw new IllegalArgumentException("Source is not a directory: " + sourceDir);
        }

        Files.walkFileTree(sourceDir, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path targetPath = targetDir.resolve(sourceDir.relativize(dir));
                if (!Files.exists(targetPath)) {
                    Files.createDirectory(targetPath);
                    System.out.println("Created directory: {0} "+ targetPath);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path targetPath = targetDir.resolve(sourceDir.relativize(file));
                Files.copy(file, targetPath, StandardCopyOption.REPLACE_EXISTING);
                System.out.println("Copied file: {0} to {1} "+ new Object[]{file, targetPath});
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                System.out.println("Failed to copy file : " + file+ exc);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    public static void moveImageResource(String originalApkPath, String targetApkPath) {


        // Define the source and target directories
        // Define the source directory
        Path sourceDir = Paths.get(originalApkPath, "res", "mipmap-hdpi");
        Path sourceFile = sourceDir.resolve("ic_background.png");

        // Define the target directories
        String[] targetDirs = {"mipmap-hdpi", "mipmap-xhdpi", "mipmap-xxhdpi", "mipmap-xxxhdpi"};

        for (String targetDirName : targetDirs) {
            // Define the target directory and file paths
            Path targetDir = Paths.get(targetApkPath, "res", targetDirName);
            Path targetFile = targetDir.resolve("ic_background.png");

            // Ensure the target directory exists
            if (!Files.exists(targetDir)) {
                try {
                    Files.createDirectories(targetDir);
                } catch (IOException e) {
                    e.printStackTrace();
                    continue;
                }
            }

            // Delete the existing target file if it exists
            if (Files.exists(targetFile)) {
                try {
                    Files.delete(targetFile);
                } catch (IOException e) {
                    e.printStackTrace();
                    continue;
                }
            }

            // Copy the file to the target directory
            try {
                Files.copy(sourceFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
                System.out.println("Copied: ic_background to " + targetDirName);
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    public static void res_values_injector(String destination_apk, String scope, String anvil_resource_map) throws IOException {

        String destinationFilePath = destination_apk + "\\res\\values\\" + scope + ".xml";

        String new_data = local_storage.read(anvil_resource_map + "\\" + scope + "_values.txt");
        System.out.println("Data to inject :  " + new_data);

        String existing_data = local_storage.read(destinationFilePath);
        System.out.println("Existing in kik  " + existing_data);

        existing_data = existing_data.replace("</resources>",new_data+"\n</resources>");

        local_storage.write(destinationFilePath, existing_data.toString());

        System.out.println("Done updating " + scope + " values");

    }

    public static void move_resources(String original_apk, String target_apk, String scope) {

        // Define the source and target directories
        Path sourceDir = Paths.get(original_apk, "res", scope);
        Path targetDir = Paths.get(target_apk, "res", scope);

        // Ensure the target directory exists
        if (!Files.exists(targetDir)) {
            try {
                Files.createDirectories(targetDir);
            } catch (IOException e) {
                e.printStackTrace();
                return;
            }
        }

        // Get all files in the source directory
        File[] files = sourceDir.toFile().listFiles();
        if (files != null) {

            for (File file : files) {

                // Check if the file name starts with "anv_" or "anvil_"
                String fileName = file.getName();
                if (fileName.startsWith("anv_") || fileName.startsWith("anvil_")) {

                    Path sourceFile = file.toPath();
                    Path targetFile = targetDir.resolve(fileName);

                    // Move the file to the target directory
                    try {

                        Files.copy(sourceFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
                        System.out.println("Done injecting "+fileName+"  "+scope);

                    } catch (IOException e) {
                        System.out.println("Little buggy : "+e);
                    }
                }
            }
        }
    }

}
