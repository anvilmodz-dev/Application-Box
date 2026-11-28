package genesys.networking.tools;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

import javax.net.ssl.*;
import java.util.zip.GZIPInputStream;

public class SafeWebReader {

    /**
     * Safely reads content from a website with multiple security checks
     *
     * @param urlString The URL to read from
     * @return The website content as a String, or null if failed
     */
    public static String readWebsiteSafely(String urlString) {
        return readWebsiteSafely(urlString, 5000, 5000, 1024 * 1024 * 10); // 10MB default limit
    }

    /**
     * Safely reads content from a website with custom timeouts and size limit
     *
     * @param urlString      The URL to read from
     * @param connectTimeout Connection timeout in milliseconds
     * @param readTimeout    Read timeout in milliseconds
     * @param maxSizeBytes   Maximum content size in bytes (prevents memory exhaustion)
     * @return The website content as a String, or null if failed
     */
    public static String readWebsiteSafely(String urlString, int connectTimeout, int readTimeout, int maxSizeBytes) {

        // Step 1: Validate URL format
        if (!isValidUrl(urlString)) {
            System.err.println("Invalid URL format: " + urlString);
            return null;
        }

        // Step 2: Check for safe protocols only
        if (!isSafeProtocol(urlString)) {
            System.err.println("Unsafe protocol. Only HTTP and HTTPS are allowed.");
            return null;
        }

        // Step 3: Prevent SSRF attacks (Server-Side Request Forgery)
        if (isPrivateOrLocalhost(urlString)) {
            System.err.println("Access to private/local IP addresses is blocked for security.");
            return null;
        }

        HttpURLConnection connection = null;

        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();

            // Step 4: Configure safe connection settings
            connection.setConnectTimeout(connectTimeout);
            connection.setReadTimeout(readTimeout);
            connection.setInstanceFollowRedirects(true); // Follow redirects
            connection.setRequestMethod("GET");

            // Step 5: Set safe headers
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Safe Web Reader)");
            connection.setRequestProperty("Accept", "text/html,text/plain,application/json,application/xml");
            connection.setRequestProperty("Accept-Encoding", "gzip, deflate");

            // Step 6: Disable automatic authentication (prevents credential leaks)
            Authenticator.setDefault(null);

            // Step 7: For HTTPS, verify certificates properly
            if (connection instanceof HttpsURLConnection) {
                HttpsURLConnection httpsConnection = (HttpsURLConnection) connection;
                // Use default SSL context (validates certificates)
                // DO NOT use custom TrustManagers that accept all certificates
            }

            // Step 8: Check response code
            int responseCode = connection.getResponseCode();
            if (responseCode < 200 || responseCode >= 400) {
                System.err.println("HTTP error code: " + responseCode);
                return null;
            }

            // Step 9: Check content length (prevent memory bombs)
            long contentLength = connection.getContentLengthLong();
            if (contentLength > maxSizeBytes) {
                System.err.println("Content too large: " + contentLength + " bytes (max: " + maxSizeBytes + ")");
                return null;
            }

            // Step 10: Read content safely with size limits
            String content = readInputStream(connection, maxSizeBytes);

            return content;

        } catch (MalformedURLException e) {
            System.err.println("Malformed URL: " + e.getMessage());
            return null;
        } catch (SocketTimeoutException e) {
            System.err.println("Connection timeout: " + e.getMessage());
            return null;
        } catch (UnknownHostException e) {
            System.err.println("Unknown host: " + e.getMessage());
            return null;
        } catch (IOException e) {
            System.err.println("IO error: " + e.getMessage());
            return null;
        } catch (Exception e) {
            System.err.println("Unexpected error: " + e.getMessage());
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Validates URL format
     */
    private static boolean isValidUrl(String urlString) {
        if (urlString == null || urlString.trim().isEmpty()) {
            return false;
        }

        try {
            URL url = new URL(urlString);
            url.toURI(); // Additional validation
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Checks if protocol is safe (HTTP/HTTPS only)
     */
    private static boolean isSafeProtocol(String urlString) {
        String lower = urlString.toLowerCase();
        return lower.startsWith("http://") || lower.startsWith("https://");
    }

    /**
     * Prevents SSRF attacks by blocking private/local IP addresses
     */
    private static boolean isPrivateOrLocalhost(String urlString) {
        try {
            URL url = new URL(urlString);
            String host = url.getHost().toLowerCase();

            // Block localhost variants
            if (host.equals("localhost") ||
                    host.equals("127.0.0.1") ||
                    host.equals("0.0.0.0") ||
                    host.startsWith("127.") ||
                    host.equals("::1") ||
                    host.equals("[::1]")) {
                return true;
            }

            // Resolve and check IP address
            InetAddress address = InetAddress.getByName(host);

            // Block private IP ranges
            return address.isLoopbackAddress() ||
                    address.isLinkLocalAddress() ||
                    address.isSiteLocalAddress() ||
                    address.isAnyLocalAddress();

        } catch (Exception e) {
            // If we can't resolve, block it to be safe
            return true;
        }
    }

    /**
     * Safely reads input stream with size limits and GZIP support
     */
    private static String readInputStream(HttpURLConnection connection, int maxSizeBytes) throws IOException {

        InputStream inputStream = connection.getInputStream();

        // Handle GZIP compression
        String encoding = connection.getContentEncoding();
        if (encoding != null && encoding.equalsIgnoreCase("gzip")) {
            inputStream = new GZIPInputStream(inputStream);
        }

        StringBuilder content = new StringBuilder();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {

            char[] buffer = new char[8192];
            int bytesRead = 0;
            int totalBytes = 0;

            while ((bytesRead = reader.read(buffer)) != -1) {
                totalBytes += bytesRead;

                // Enforce size limit during reading (prevents decompression bombs)
                if (totalBytes > maxSizeBytes) {
                    throw new IOException("Content exceeded maximum size limit");
                }

                content.append(buffer, 0, bytesRead);
            }
        }

        return content.toString();
    }

    /**
     * Alternative: Read as bytes (for binary content)
     */
    public static byte[] readWebsiteAsBytes(String urlString, int maxSizeBytes) {

        if (!isValidUrl(urlString) || !isSafeProtocol(urlString) || isPrivateOrLocalhost(urlString)) {
            return null;
        }

        HttpURLConnection connection = null;

        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);

            int responseCode = connection.getResponseCode();
            if (responseCode < 200 || responseCode >= 400) {
                return null;
            }

            try (InputStream is = connection.getInputStream();
                 ByteArrayOutputStream baos = new ByteArrayOutputStream()) {

                byte[] buffer = new byte[8192];
                int bytesRead;
                int totalBytes = 0;

                while ((bytesRead = is.read(buffer)) != -1) {
                    totalBytes += bytesRead;
                    if (totalBytes > maxSizeBytes) {
                        throw new IOException("Content too large");
                    }
                    baos.write(buffer, 0, bytesRead);
                }

                return baos.toByteArray();
            }

        } catch (Exception e) {
            System.err.println("Error reading website: " + e.getMessage());
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

}