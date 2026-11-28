package genesys.tools.notepad;

import java.io.IOException;
import java.nio.file.Path;

import static spawner.main_frame.appendToLog;

public class note_pad_plus_events {

    public static final String NOTEPAD_PATH = "C:\\Program Files\\Notepad++\\notepad++.exe";

    public static void openWithNotepad(Path pathToOpen, String notepadExe, Boolean should_open) {
        try {

            if (should_open){
                ProcessBuilder processBuilder = new ProcessBuilder(notepadExe, pathToOpen.toString());
                processBuilder.start();
                appendToLog(" Action: File opened with Notepad++"+"\n","info");
            }

        } catch (IOException e) {
            appendToLog("Error: Could not open file with Notepad++."+"\n","error");
            appendToLog("Executable path used: " + notepadExe+"\n","error");
            e.printStackTrace();
        }
    }

}
