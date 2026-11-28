package genesys.networking.local;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static spawner.main_frame.appendToLog;

public class server {

    private static final int THREAD_POOL_SIZE = 20;

    public static void start_wooden_server(int PORT){

        new Thread(() -> {

            ExecutorService threadPool = Executors.newFixedThreadPool(THREAD_POOL_SIZE);

            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                appendToLog("Server shutting down...", "debug");
                threadPool.shutdownNow();
            }));

            try (ServerSocket serverSocket = new ServerSocket(PORT)) {
                appendToLog("=== Server started on port " + PORT + " ===","debug");
                appendToLog("Waiting for connections...","debug");

                while (!serverSocket.isClosed()) {

                    try {

                        Socket clientSocket = serverSocket.accept();
                        appendToLog("Accepted connection from " + clientSocket.getRemoteSocketAddress(),"debug");

                        threadPool.execute(new client_handler(clientSocket));

                    } catch (IOException e) {
                        appendToLog("Error accepting connection: " + e.getMessage(),"debug");
                    }

                }

            } catch (IOException e) {
                e.printStackTrace();
            } finally {
                threadPool.shutdown();
            }

        }).start();

    }

}