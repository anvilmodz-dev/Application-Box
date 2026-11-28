package genesys.anvil_logic.modules.frida.installer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

public class install_frida {

    public static void install_frida_cmd(String[] args) {
        try {
            // Check Python installation
            System.out.println("Checking Python installation...");
            if (!isCommandAvailable("python --version")) {
                System.out.println("Python is not installed or not added to PATH. Please install Python 3.x and add to PATH.");
                return;
            } else {
                System.out.println("Python is installed.");
            }

            // Check pip installation
            System.out.println("Checking pip installation...");
            if (!isCommandAvailable("pip --version")) {
                System.out.println("pip is not installed or not added to PATH. Please install pip.");
                return;
            } else {
                System.out.println("pip is installed.");
            }

            // Upgrade pip (optional)
            System.out.println("Upgrading pip...");
            runCommand("pip", "install", "--upgrade", "pip");

            // Install frida-tools
            System.out.println("Installing frida-tools...");
            runCommand("pip", "install", "frida-tools");

            System.out.println("Frida installation process completed.");

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // Method to check if a command is available
    private static boolean isCommandAvailable(String command) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(parseCommand(command));
        pb.redirectErrorStream(true);
        Process process = pb.start();

        BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
        String line;
        String output = "";
        while ((line = reader.readLine()) != null) {
            output += line;
        }

        int exitCode = process.waitFor();
        // If command executes successfully, exit code is 0
        return exitCode == 0;
    }

    // Method to run a command with arguments
    private static void runCommand(String... command) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        Process process = pb.start();

        BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
        String line;
        while ((line = reader.readLine()) != null) {
            System.out.println(line);
        }

        int exitCode = process.waitFor();
        System.out.println("Command " + String.join(" ", command) + " exited with code " + exitCode);
        if (exitCode != 0) {
            System.out.println("Error executing command: " + String.join(" ", command));
        }
    }

    // Helper to parse command string into command and args
    private static String[] parseCommand(String command) {
        return command.split(" ");
    }

}
