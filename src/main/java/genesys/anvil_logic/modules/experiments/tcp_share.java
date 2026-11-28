package genesys.anvil_logic.modules.experiments;

import java.io.*;
import java.net.*;

public class tcp_share {

    private static final int BUFFER_SIZE = 64 * 1024;

    ///

    public static void main(String[] args) {
        int port = 9090; // Replace with your desired port
        startServer(port);
    }

    ///

    public static void startServer(int port) {

        try (ServerSocket serverSocket = new ServerSocket(port)) {
            while (true) {
                try {
                    Socket clientSocket = serverSocket.accept();
                    System.out.println("Accepted connection from: " + clientSocket.getRemoteSocketAddress());
                    handleClient(clientSocket);
                } catch (IOException e) {
                    System.err.println("Error accepting connection: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("Could not start server on port " + port);
            e.printStackTrace();
        }
    }

    ///

    private static void handleClient(Socket socket) {
        try (InputStream in = socket.getInputStream();
             BufferedInputStream bis = new BufferedInputStream(in)) {

            // Read header line
            BufferedReader reader = new BufferedReader(new InputStreamReader(bis));
            String headerLine = reader.readLine();

            if (headerLine == null || headerLine.isEmpty()) {
                System.out.println("Empty header received");
                return;
            }

            // Parse header: filename|filesize|index|total
            String[] headerParts = headerLine.split("\\|");
            if (headerParts.length != 4) {
                System.out.println("Invalid header format");
                return;
            }

            String filename = headerParts[0];
            long filesize = Long.parseLong(headerParts[1]);
            int index = Integer.parseInt(headerParts[2]);
            int totalFiles = Integer.parseInt(headerParts[3]);

            System.out.println("Receiving file: " + filename);
            System.out.println("Size: " + filesize + " bytes");
            System.out.println("File index: " + index + " of " + totalFiles);

            // Prepare to read the file data
            File outputFile = new File("received_" + filename);
            try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                long remaining = filesize;
                int read;

                while (remaining > 0 && (read = bis.read(buffer, 0, (int) Math.min(buffer.length, remaining))) != -1) {
                    fos.write(buffer, 0, read);
                    remaining -= read;
                }

                System.out.println("File received: " + outputFile.getAbsolutePath());
            }

        } catch (IOException e) {
            System.err.println("Error handling client: " + e.getMessage());
        } finally {
            try {
                socket.close();
            } catch (IOException e) {
                System.err.println("Error closing socket: " + e.getMessage());
            }
        }
    }

}

