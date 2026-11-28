package genesys.anvil_logic.modules.modding.package_injection_tool;

import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

import static spawner.main_frame.appendToLog;

public class mod_packaging_tool {

    public static void prep_merger(String baseDirectory, String newFolderName) throws IOException {

        appendToLog("///////////////////////////////////////////////", "important");
        appendToLog("[PREPARE] Base Directory  : " + baseDirectory,    "important");
        appendToLog("[PREPARE] Folder Name     : " + newFolderName ,   "important");

        List<String> smaliFolderPrefixes = Arrays.asList("smali_classes", "smali");

        // Create a new folder for moving the smali folders
        Path newFolderPath = Paths.get(baseDirectory, newFolderName);
        Files.createDirectories(newFolderPath);

        // List all subdirectories in the base directory
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(Paths.get(baseDirectory))) {
            for (Path entry : stream) {
                if (Files.isDirectory(entry)) {
                    String folderName = entry.getFileName().toString();

                    // Check if the folder name starts with one of the specified prefixes
                    for (String prefix : smaliFolderPrefixes) {
                        if (folderName.startsWith(prefix)) {
                            // Move the folder to the new location
                            Path destination = newFolderPath.resolve(folderName);
                            Files.move(entry, destination, StandardCopyOption.REPLACE_EXISTING);
                            appendToLog("[PREP] Completed moving folder: " + folderName + "\n", "info");
                            break;
                        }
                    }
                }
            }
        }

        appendToLog("[PREP] All matching folders have been moved to: " + newFolderPath.toString(), "result");

    }

    public static void move_folder_and_subdirs(String originPath, String destinationPath) throws IOException {

        appendToLog("///////////////////////////////////////////////", "important");
        appendToLog("[MOVE] Origin         : " + originPath,           "important");
        appendToLog("[MOVE] Destination    : " + destinationPath ,     "important");

        Path origin = Paths.get(originPath);
        Path destination = Paths.get(destinationPath);

        if (!Files.exists(origin)) {
            appendToLog("[ERROR] Origin path is missing: " + originPath + "\n", "error");
            return;
        }

        if (Files.exists(destination)) {
            Files.walk(destination)
                    .sorted(Comparator.reverseOrder())
                    .map(Path::toFile)
                    .forEach(File::delete);
        }

        if (Files.isDirectory(origin)) {
            Files.walkFileTree(origin, new SimpleFileVisitor<Path>() {
                @NotNull
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    Path target = destination.resolve(origin.relativize(dir));
                    Files.createDirectories(target);
                    return FileVisitResult.CONTINUE;
                }

                @NotNull
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Path target = destination.resolve(origin.relativize(file));
                    Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
                    return FileVisitResult.CONTINUE;
                }
            });
        } else {
            Files.copy(origin, destination, StandardCopyOption.REPLACE_EXISTING);
        }

        appendToLog("[MOVE] Moved   : " + origin, "result");

    }

    public static void mergeSubdirectories(Path sourceDir, Path targetDir) throws IOException {

        appendToLog("///////////////////////////////////////////////",    "important");
        appendToLog("[MOVE] Merging  Dir       : " + sourceDir,           "important");
        appendToLog("[MOVE] Target   Dir       : " + targetDir ,          "important");

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(sourceDir)) {
            for (Path subdirectory : stream) {
                if (Files.isDirectory(subdirectory) && !subdirectory.equals(targetDir)) {
                    appendToLog("[MERGE] Processing directory: " + subdirectory + "\n", "info");
                    mergeDirectories(subdirectory, targetDir);
                }
            }
        }
    }

    public static void mergeDirectories(Path sourceDir, Path targetDir) throws IOException {

        Files.walkFileTree(sourceDir, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path targetFile = targetDir.resolve(sourceDir.relativize(file));
                Files.copy(file, targetFile, StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                appendToLog("[ERROR] Failed to copy file: " + file + " | Reason: " + exc.getMessage() + "\n", "info");
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path targetDirPath = targetDir.resolve(sourceDir.relativize(dir));
                if (!Files.exists(targetDirPath)) {
                    Files.createDirectories(targetDirPath);
                }
                return FileVisitResult.CONTINUE;
            }
        });

        // Delete the source directory after merging
        Files.walkFileTree(sourceDir, new DeleteDirectoryVisitor());

        appendToLog("[MOVE] Merged", "result");

    }

    private static class DeleteDirectoryVisitor extends SimpleFileVisitor<Path> {
        @NotNull
        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
            Files.delete(file);
            return FileVisitResult.CONTINUE;
        }

        @NotNull
        @Override
        public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
            Files.delete(dir);
            return FileVisitResult.CONTINUE;
        }
    }
}