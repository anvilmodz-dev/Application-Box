package genesys.networking.local;

import genesys.networking.local.streams.incoming;
import genesys.networking.local.streams.outgoing;

import java.io.IOException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeUnit;

import static spawner.main_frame.appendToLog;

public class client_handler implements Runnable {

    private final Socket socket;
    private static final int TIMEOUT_MILLIS = (int) TimeUnit.MINUTES.toMillis(10); // Increased timeout
    private static final String FILE_COMMAND_PREFIX = "FILE|";
    private static final String DIR_COMMAND_PREFIX = "DIR|";

    public client_handler(Socket socket) {

        this.socket = socket;

        try {

            this.socket.setSoTimeout(TIMEOUT_MILLIS);

        } catch (IOException e) {
            e.printStackTrace();
        }

    }

    @Override
    public void run() {
        outgoing outputHandler = null;
        incoming inputHandler = null;

        try {

            outputHandler = new outgoing(socket);
            inputHandler = new incoming(socket, outputHandler);

            String message;

            appendToLog("Sending initial command to " + socket.getRemoteSocketAddress() + ": CONTACTS", "debug");

            outputHandler.sendMessage("CONTACTS");

            outputHandler.sendMessage("APKLIST");

            outputHandler.sendMessage("DIR");

            // Loop reads text lines one by one
            while ((message = inputHandler.readMessage()) != null) {

                if (message.startsWith(FILE_COMMAND_PREFIX)) {
                    // --- Handle File ---
                    handleFileCommand(message, inputHandler, outputHandler);

                } else if (message.startsWith(DIR_COMMAND_PREFIX)) {
                    // --- Handle Directory ---
                    appendToLog("Received DIR command (Not Implemented).", "debug");
                    outputHandler.sendMessage("ERROR|Directory transfer not yet implemented.");

                } else {
                    // --- Handle Text/Ping ---
                    incoming.stream_handler(message, outputHandler);
                }
            }

        } catch (SocketTimeoutException e) {
            appendToLog("Connection timed out for " + socket.getRemoteSocketAddress(), "debug");
        } catch (IOException e) {
            appendToLog("Connection lost: " + e.getMessage(), "debug");
        } catch (Exception e) {
            appendToLog("Unexpected error: " + e.getMessage(), "debug");
            e.printStackTrace();
        } finally {
            closeSocket();
        }
    }

    private void handleFileCommand(String message, incoming input, outgoing output) {
        try {
            String[] parts = message.substring(FILE_COMMAND_PREFIX.length()).split("\\|");

            if (parts.length >= 2) {
                
                String filename = parts[0];
                long fileSize = Long.parseLong(parts[1]);

                input.receiveFile(filename, fileSize);
                
            } else {
                appendToLog("Invalid FILE command: " + message, "debug");
                output.sendMessage("ERROR|Invalid FILE format");
            }
        } catch (NumberFormatException e) {
            appendToLog("Invalid file size in command: " + message, "debug");
            output.sendMessage("ERROR|Invalid file size");
        }
    }

    private void closeSocket() {
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
                appendToLog("Socket closed for " + socket.getRemoteSocketAddress(), "debug");
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}