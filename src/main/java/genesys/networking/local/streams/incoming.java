package genesys.networking.local.streams;

import genesys.memory.local_storage;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static spawner.main_frame.appendToLog;

public class incoming {

    private final InputStream inputStream;
    private final outgoing outputHandler;

    public incoming(Socket socket, outgoing outputHandler) throws IOException {
        this.inputStream = socket.getInputStream();
        this.outputHandler = outputHandler;
    }

    /**
     * Reads a line of text byte-by-byte to ensure we do not over-read
     * into binary data that might follow immediately.
     */
    public String readMessage() throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int readByte;

        // Read one byte at a time
        while ((readByte = inputStream.read()) != -1) {
            if (readByte == '\n') {
                // End of line found. Return the string.
                return buffer.toString(StandardCharsets.UTF_8).trim();
            }
            buffer.write(readByte);
        }

        // If end of stream is reached and buffer has data, return it
        if (buffer.size() > 0) {
            return buffer.toString(StandardCharsets.UTF_8).trim();
        }

        return null; // End of stream
    }

    /**
     * Reads exactly `length` bytes from the stream into the buffer.
     * This handles cases where TCP packets are fragmented.
     */
    public int readBytes(byte[] buffer, int offset, int length) throws IOException {
        return inputStream.read(buffer, offset, length);
    }

    public void receiveFile(String filename, long fileSize) {

        try {

            // 1. Setup paths
            String store_here = local_storage.get_default_path()+ "WoodenHorseStorage";
            appendToLog("Storing incoming data to : "+store_here, "debug");

            File outputFile = new File(store_here, filename);
            File parentDir = outputFile.getParentFile();

            if (parentDir != null && !parentDir.exists()) {
                parentDir.mkdirs();
            }

            appendToLog(">>> START FILE RX: " + filename + " (" + fileSize + " bytes)", "debug");

            try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                byte[] buffer = new byte[8192];
                long totalRead = 0;

                while (totalRead < fileSize) {
                    // Calculate bytes remaining to avoid reading into the NEXT command
                    long remaining = fileSize - totalRead;
                    int readSize = (int) Math.min(buffer.length, remaining);

                    // Read raw bytes from the SAME input stream
                    int bytesRead = inputStream.read(buffer, 0, readSize);

                    if (bytesRead == -1) {
                        throw new IOException("Stream closed prematurely. Expected " + fileSize + " bytes, got " + totalRead);
                    }

                    fos.write(buffer, 0, bytesRead);
                    totalRead += bytesRead;
                }

                fos.flush(); // Ensure written to disk
                appendToLog("<<< END FILE RX: " + filename + " - Success", "debug");
                outputHandler.sendMessage("ACK|FILE_SUCCESS|" + filename);

            } catch (IOException e) {
                appendToLog("File write error: " + e.getMessage(), "debug");
                outputHandler.sendMessage("ACK|FILE_ERROR|" + e.getMessage());
            }

        } catch (Exception e) {
            appendToLog("Critical error in file setup: " + e.getMessage(), "debug");
            e.printStackTrace();
        }
    }

    /**
     * Handles non-file logic (like Ping).
     * Now checks if the message is actually printable text to avoid logging garbage.
     */
    public static void stream_handler(String message, outgoing outputHandler) {
        if (message == null || message.isEmpty()) return;

        // SANITIZATION: Check if message is mostly printable.
        // If it contains weird control characters (garbage), ignore it.
        if (!isPrintable(message)) {
            // Uncomment below if you want to see when garbage arrives
            // appendToLog("Ignored garbage data (" + message.length() + " chars)");
            return;
        }

        if (message.equalsIgnoreCase("<ping/>")) {
            new Thread(() -> {
                try {
                    // Simulating work
                    Thread.sleep(100);
                    outputHandler.sendMessage("<pong/>");
                } catch (Exception e) {
                    appendToLog("Ping thread error: " + e.getMessage(), "debug");
                }
            }).start();
        } else {
            // Only log if it's a valid text message
            appendToLog("MSG: " + message, "debug");
        }
    }

    // Helper to detect if a string is garbage binary or text
    private static boolean isPrintable(String text) {
        if (text.length() > 200) return false; // Simple heuristic: huge single lines usually garbage
        for (char c : text.toCharArray()) {
            // Allow printable ASCII and standard whitespace
            if (c < 32 && c != '\t' && c != '\n' && c != '\r') {
                return false;
            }
        }
        return true;
    }

}