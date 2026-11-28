package genesys.networking.local.streams;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static spawner.main_frame.appendToLog;

public class outgoing {

    private final OutputStream outputStream;
    private static final byte[] NEWLINE = "\n".getBytes(StandardCharsets.UTF_8);

    public outgoing(Socket socket) throws IOException {
        this.outputStream = socket.getOutputStream();
    }

    /**
     * Sends raw bytes to the client.
     * Synchronized to prevent data interleaving from multiple threads.
     */
    public synchronized void sendBytes(byte[] data, int length) throws IOException {
        outputStream.write(data, 0, length);
        outputStream.flush();
    }

    /**
     * Sends a text message followed by a newline.
     * Synchronized to ensure thread safety (e.g. ping thread vs main thread).
     */
    public synchronized void sendMessage(String message) {
        try {
            if (message != null && !message.isEmpty()) {
                byte[] messageBytes = message.getBytes(StandardCharsets.UTF_8);

                outputStream.write(messageBytes);
                outputStream.write(NEWLINE);
                outputStream.flush();

                // Logging for debug (optional, can be noisy)
                 System.out.println("Sent: " + message);
            }
        } catch (IOException e) {
            appendToLog("Error sending message: " + e.getMessage(), "error");
        }
    }
}