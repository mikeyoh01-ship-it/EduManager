package kr.co.eduinsoft.eduops.common.integration;

import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

@Component("clamav")
public class ClamAvScanner implements HealthIndicator {

    private static final int CHUNK_SIZE = 64 * 1024;
    private static final int MAX_RESPONSE_BYTES = 4096;

    private final EduOpsProperties.Clamav properties;

    public ClamAvScanner(EduOpsProperties properties) {
        this.properties = properties.getClamav();
    }

    /** Streams content directly to clamd; the caller retains ownership of the input stream. */
    public ScanResult scan(InputStream content) throws IOException {
        if (content == null) {
            throw new IllegalArgumentException("Scan content is required.");
        }
        long maxBytes = properties.getMaxScanBytes();
        if (maxBytes < 1) {
            throw new IllegalStateException("ClamAV scan size limit is not configured.");
        }

        try (Socket socket = connect();
             DataOutputStream output = new DataOutputStream(socket.getOutputStream())) {
            output.write(new byte[]{'z', 'I', 'N', 'S', 'T', 'R', 'E', 'A', 'M', 0});
            byte[] chunk = new byte[CHUNK_SIZE];
            long total = 0;
            while (true) {
                int allowed = (int) Math.min(chunk.length, maxBytes - total + 1);
                int count = content.read(chunk, 0, allowed);
                if (count < 0) {
                    break;
                }
                if (count == 0) {
                    int singleByte = content.read();
                    if (singleByte < 0) {
                        break;
                    }
                    chunk[0] = (byte) singleByte;
                    count = 1;
                }
                if (total + count > maxBytes) {
                    throw new IOException("File exceeds the configured ClamAV scan size limit.");
                }
                output.writeInt(count);
                output.write(chunk, 0, count);
                total += count;
            }
            output.writeInt(0);
            output.flush();

            String response = readResponse(socket);
            if (response.endsWith(" OK")) {
                return ScanResult.CLEAN;
            }
            if (response.contains(" FOUND")) {
                return ScanResult.INFECTED;
            }
            throw new IOException("ClamAV did not return a successful scan result.");
        }
    }

    public void ping() throws IOException {
        try (Socket socket = connect();
             DataOutputStream output = new DataOutputStream(socket.getOutputStream())) {
            output.write(new byte[]{'z', 'P', 'I', 'N', 'G', 0});
            output.flush();
            if (!"PONG".equals(readResponse(socket))) {
                throw new IOException("ClamAV health check failed.");
            }
        }
    }

    @Override
    public Health health() {
        try {
            ping();
            return Health.up().build();
        } catch (IOException | RuntimeException ex) {
            return Health.down().build();
        }
    }

    private Socket connect() throws IOException {
        int timeout = properties.getTimeoutMillis();
        if (timeout < 1 || properties.getPort() < 1 || properties.getPort() > 65535) {
            throw new IllegalStateException("ClamAV connection settings are invalid.");
        }
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(properties.getHost(), properties.getPort()), timeout);
            socket.setSoTimeout(timeout);
            socket.setTcpNoDelay(true);
            return socket;
        } catch (IOException | RuntimeException ex) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Preserve the original connection error.
            }
            throw ex;
        }
    }

    private static String readResponse(Socket socket) throws IOException {
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        try (InputStream input = socket.getInputStream()) {
            while (response.size() < MAX_RESPONSE_BYTES) {
                int value = input.read();
                if (value < 0 || value == 0 || value == '\n') {
                    break;
                }
                response.write(value);
            }
        }
        if (response.size() == MAX_RESPONSE_BYTES) {
            throw new IOException("ClamAV response exceeded the allowed size.");
        }
        return response.toString(java.nio.charset.StandardCharsets.UTF_8).trim();
    }

    public enum ScanResult {
        CLEAN,
        INFECTED
    }
}
