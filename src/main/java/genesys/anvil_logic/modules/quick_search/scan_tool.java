package genesys.anvil_logic.modules.quick_search;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static genesys.tools.notepad.note_pad_plus_events.NOTEPAD_PATH;
import static genesys.tools.notepad.note_pad_plus_events.openWithNotepad;
import static spawner.main_frame.appendToLog;
import static genesys.memory.local_storage.selectDirectory;

public class scan_tool {

    private static final String SMALI_GLOB = "smali*";

    ///

    public static void run_scan_tool(String[] stringsToFind,Boolean should_open) throws IOException {
        appendToLog("Scanning module initialized\n","info");

        String apkRootPathString = String.valueOf(selectDirectory("Select decompiled root directory"));
        Path apkRootPath = Path.of(apkRootPathString);

        scanSmaliDirectories(apkRootPath, stringsToFind, should_open);

        appendToLog("--- SCANNING COMPLETE ---\n","result");
    }

    ///

    public static void scanSmaliDirectories(Path targetAppDir, String[] stringsToFind, Boolean should_open) throws IOException {

        if (stringsToFind == null || stringsToFind.length == 0) {
            System.err.println("Error: No strings provided to search for.");
            return;
        }

        appendToLog("-----------------------------","info");
        appendToLog("Starting **THOROUGH** scan in: " + targetAppDir.getFileName()+"\n","info");
        appendToLog("Scanning for words: " + Arrays.toString(stringsToFind)+"\n","info");

        List<Path> smaliDirectories = new ArrayList<>();

        // 1. Find all 'smali*' directories
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(targetAppDir, SMALI_GLOB)) {
            for (Path entry : stream) {
                if (Files.isDirectory(entry)) {
                    smaliDirectories.add(entry);
                }
            }
        }

        if (smaliDirectories.isEmpty()) {
            appendToLog("Warning: No smali directories found in the root path using the pattern 'smali*'."+"\n","error");
            return;
        }

        appendToLog("\nFound " + smaliDirectories.size() + " Smali directories: " + smaliDirectories,"info");
        appendToLog("Starting comprehensive file traversal (all files will be checked)..."+"\n","info");

        // 2. Scan each smali directory and its subdirectories
        for (Path smaliDir : smaliDirectories) {
            appendToLog("\nScanning directory: " + smaliDir.getFileName(),"info");
            AtomicInteger filesScanned = new AtomicInteger(0);

            Files.walkFileTree(smaliDir, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    filesScanned.incrementAndGet();
                    scanFileForStrings(file, stringsToFind, should_open);
                    return FileVisitResult.CONTINUE;
                }
            });
            appendToLog("Finished scanning. Total files checked in " + smaliDir.getFileName() + ": " + filesScanned.get()+"\n","info");
        }
    }

    private static void scanFileForStrings(Path file, String[] stringsToFind, Boolean should_open) throws IOException {
        // Use a flag to ensure the file is only opened once, even if multiple strings are found
        boolean fileOpened = false;

        // Read lines using a standard UTF-8 charset
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);

        for (String line : lines) {

            for (String stringToFind : stringsToFind) {

                if (line.contains(stringToFind)) {

                    // Log the finding
                    appendToLog("[MATCH FOUND]"+"\n","info");
                    appendToLog("  String: '" + stringToFind + "'","info");
                    appendToLog("  Path:   " + file,"info");

                    // Open the file only if it hasn't been opened yet
                    if (!fileOpened) {
                        openWithNotepad(file, NOTEPAD_PATH,should_open);
                        fileOpened = true;
                    }

                    // Since the file is already opened, we can break the inner loop
                    // (searching through stringsToFind) and continue checking the next line.
                    break;

                }
            }
        }
    }

}