package kr.co.eduinsoft.eduops.common.integration;

import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Component
@ConditionalOnProperty(prefix = "eduops.bao", name = "enabled", havingValue = "true")
public class OpenBaoTransitClient {

    private static final Pattern KEY_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private static final Pattern CIPHERTEXT = Pattern.compile("vault:v[1-9][0-9]*:[A-Za-z0-9+/=]+");
    private static final String TOKEN_RENEW_INCREMENT = "5m";

    private final EduOpsProperties.Bao properties;
    private final ObjectMapper objectMapper;
    private final URI baseUri;
    private final HttpClient httpClient;
    private final Duration timeout;
    private final TokenState[] tokens = new TokenState[Operation.values().length];

    public OpenBaoTransitClient(EduOpsProperties properties, ObjectMapper objectMapper) throws Exception {
        this.properties = properties.getBao();
        this.objectMapper = objectMapper;
        URI configuredUri = URI.create(this.properties.getUrl());
        if (!"https".equalsIgnoreCase(configuredUri.getScheme()) || configuredUri.getHost() == null
                || configuredUri.getUserInfo() != null || configuredUri.getQuery() != null || configuredUri.getFragment() != null
                || (configuredUri.getPath() != null && !configuredUri.getPath().isBlank() && !"/".equals(configuredUri.getPath()))) {
            throw new IllegalStateException("OpenBao URL must use HTTPS.");
        }
        if (this.properties.getCaFile() == null || this.properties.getCaFile().isBlank()
                || this.properties.getTimeoutMillis() < 1 || this.properties.getTimeoutMillis() > 30000) {
            throw new IllegalStateException("OpenBao CA and timeout must be configured.");
        }
        this.baseUri = configuredUri;
        this.timeout = Duration.ofMillis(this.properties.getTimeoutMillis());
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .sslContext(sslContext(Path.of(this.properties.getCaFile())))
                .build();
    }

    // Readiness establishes TLS on the same connection pool used for AppRole and Transit.
    boolean isAvailable() {
        try {
            HttpRequest request = HttpRequest.newBuilder(baseUri.resolve("/v1/sys/health"))
                    .timeout(timeout).GET().build();
            return httpClient.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception ex) {
            return false;
        }
    }

    public String encrypt(UUID payeeId, UUID secureRecordId, SensitiveField field, String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) {
            throw new IllegalArgumentException("Sensitive plaintext is required.");
        }
        String key = keyFor(field);
        byte[] plaintextBytes = plaintext.getBytes(StandardCharsets.UTF_8);
        try {
            Map<String, Object> request = Map.of(
                    "plaintext", Base64.getEncoder().encodeToString(plaintextBytes),
                    "associated_data", associatedData(payeeId, secureRecordId, field)
            );
            Map<String, Object> response = post("transit/encrypt/" + key, request, token(Operation.ENCRYPT));
            String ciphertext = nestedString(response, "data", "ciphertext");
            if (!CIPHERTEXT.matcher(ciphertext).matches()) {
                throw new OpenBaoUnavailableException();
            }
            return ciphertext;
        } finally {
            Arrays.fill(plaintextBytes, (byte) 0);
        }
    }

    public String decrypt(UUID payeeId, UUID secureRecordId, SensitiveField field, String ciphertext) {
        if (ciphertext == null || ciphertext.length() > 16384 || !CIPHERTEXT.matcher(ciphertext).matches()) {
            throw new IllegalArgumentException("Transit ciphertext is invalid.");
        }
        String key = keyFor(field);
        Map<String, Object> request = Map.of(
                "ciphertext", ciphertext,
                "associated_data", associatedData(payeeId, secureRecordId, field)
        );
        Map<String, Object> response = post("transit/decrypt/" + key, request, token(Operation.DECRYPT));
        byte[] plaintextBytes;
        try {
            plaintextBytes = Base64.getDecoder().decode(nestedString(response, "data", "plaintext"));
        } catch (IllegalArgumentException ex) {
            throw new OpenBaoUnavailableException();
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(plaintextBytes))
                    .toString();
        } catch (CharacterCodingException ex) {
            throw new OpenBaoUnavailableException();
        } finally {
            Arrays.fill(plaintextBytes, (byte) 0);
        }
    }

    public String wrapFileKey(UUID id, byte[] key) {
        if (key.length != 32) throw new IllegalArgumentException("Invalid file key length");
        Map<String, Object> response = post("transit/encrypt/attachment-dek", Map.of(
                "associated_data", fileBinding(id), "plaintext", Base64.getEncoder().encodeToString(key)),
                token(Operation.ENCRYPT));
        String wrapped = nestedString(response, "data", "ciphertext");
        if (!CIPHERTEXT.matcher(wrapped).matches()) throw new OpenBaoUnavailableException();
        return wrapped;
    }

    public byte[] unwrapFileKey(UUID id, String wrapped) {
        if (!CIPHERTEXT.matcher(wrapped).matches()) throw new OpenBaoUnavailableException();
        Map<String, Object> response = post("transit/decrypt/attachment-dek", Map.of(
                "associated_data", fileBinding(id), "ciphertext", wrapped), token(Operation.DECRYPT));
        try {
            byte[] key = Base64.getDecoder().decode(nestedString(response, "data", "plaintext"));
            if (key.length == 32) return key;
            Arrays.fill(key, (byte) 0);
        } catch (IllegalArgumentException invalid) {
            throw new OpenBaoUnavailableException();
        }
        throw new OpenBaoUnavailableException();
    }

    private static String fileBinding(UUID id) {
        return Base64.getEncoder().encodeToString(("eduops:attachment:v1:" + id).getBytes(StandardCharsets.UTF_8));
    }

    private String token(Operation operation) {
        synchronized (tokens) {
            long now = System.nanoTime();
            TokenState state = tokens[operation.ordinal()];
            if (state != null && now < state.refreshAtNanos()) {
                return state.value();
            }
            if (state != null && !state.renewable() && now < state.expiresAtNanos()) {
                return state.value();
            }
            if (state != null && state.renewable() && now < state.expiresAtNanos()) {
                try {
                    Map<String, Object> renewed = post("auth/token/renew-self",
                            Map.of("increment", TOKEN_RENEW_INCREMENT), state.value());
                    TokenState updated = tokenState(renewed, state.value());
                    tokens[operation.ordinal()] = updated;
                    return updated.value();
                } catch (OpenBaoUnavailableException renewalFailure) {
                    // Re-authenticate below; never continue with a token the server refused to renew.
                    tokens[operation.ordinal()] = null;
                }
            }

            String roleId = operation == Operation.ENCRYPT
                    ? properties.getEncryptionRoleId() : properties.getDecryptionRoleId();
            String secretId = operation == Operation.ENCRYPT
                    ? properties.getEncryptionSecretId() : properties.getDecryptionSecretId();
            if (roleId == null || roleId.isBlank() || secretId == null || secretId.isBlank()) {
                throw new OpenBaoUnavailableException();
            }
            roleId = roleId.strip();
            secretId = secretId.strip();
            Map<String, Object> login = post("auth/approle/login", Map.of("role_id", roleId, "secret_id", secretId), null);
            TokenState authenticated = tokenState(login, null);
            tokens[operation.ordinal()] = authenticated;
            return authenticated.value();
        }
    }

    private TokenState tokenState(Map<String, Object> response, String fallbackToken) {
        Map<String, Object> auth = nestedMap(response, "auth");
        Object tokenValue = auth.get("client_token");
        String value = tokenValue instanceof String token && !token.isBlank() ? token : fallbackToken;
        Object ttlValue = auth.get("lease_duration");
        long ttlSeconds = ttlValue instanceof Number number ? number.longValue() : 0;
        if (value == null || value.isBlank() || ttlSeconds < 1 || ttlSeconds > 86400) {
            throw new OpenBaoUnavailableException();
        }
        boolean renewable = Boolean.TRUE.equals(auth.get("renewable"));
        long now = System.nanoTime();
        long ttlNanos = Duration.ofSeconds(ttlSeconds).toNanos();
        long refreshNanos = Math.max(Duration.ofSeconds(1).toNanos(), ttlNanos * 2 / 3);
        return new TokenState(value, renewable, now + refreshNanos, now + ttlNanos);
    }

    private Map<String, Object> post(String path, Map<String, Object> payload, String token) {
        byte[] body = null;
        try {
            body = objectMapper.writeValueAsBytes(payload);
            HttpRequest.Builder builder = HttpRequest.newBuilder(baseUri.resolve("/v1/" + path))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
            if (token != null) {
                builder.header("X-Vault-Token", token);
            }
            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new OpenBaoUnavailableException(path, "HTTP_" + response.statusCode());
            }
            return objectMapper.readValue(response.body(), Map.class);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new OpenBaoUnavailableException(path, "INTERRUPTED");
        } catch (java.net.http.HttpTimeoutException ex) {
            throw new OpenBaoUnavailableException(path, "TIMEOUT");
        } catch (javax.net.ssl.SSLException ex) {
            throw new OpenBaoUnavailableException(path, "TLS");
        } catch (java.io.IOException ex) {
            throw new OpenBaoUnavailableException(path, "IO");
        } catch (Exception ex) {
            if (ex instanceof OpenBaoUnavailableException unavailable) {
                throw unavailable;
            }
            throw new OpenBaoUnavailableException(path, "INVALID_RESPONSE");
        } finally {
            if (body != null) {
                Arrays.fill(body, (byte) 0);
            }
        }
    }

    private String keyFor(SensitiveField field) {
        String key = switch (field) {
            case RRN -> properties.getRrnKey();
            case BANK_ACCOUNT -> properties.getAccountKey();
            case ACCOUNT_HOLDER -> properties.getHolderKey();
        };
        if (key == null || !KEY_NAME.matcher(key).matches()) {
            throw new OpenBaoUnavailableException();
        }
        return key;
    }

    private static String associatedData(UUID payeeId, UUID secureRecordId, SensitiveField field) {
        if (payeeId == null || secureRecordId == null || field == null) {
            throw new IllegalArgumentException("Payee, secure record, and field identifiers are required.");
        }
        String binding = "eduops:payee-secure:v1:" + payeeId + ":" + secureRecordId + ":" + field.name();
        return Base64.getEncoder().encodeToString(binding.getBytes(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> nestedMap(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (!(value instanceof Map<?, ?> nested)) {
            throw new OpenBaoUnavailableException();
        }
        return (Map<String, Object>) nested;
    }

    private static String nestedString(Map<String, Object> map, String parent, String child) {
        Object value = nestedMap(map, parent).get(child);
        if (!(value instanceof String string) || string.isBlank()) {
            throw new OpenBaoUnavailableException();
        }
        return string;
    }

    private static SSLContext sslContext(Path caPath) throws Exception {
        CertificateFactory certificateFactory = CertificateFactory.getInstance("X.509");
        X509Certificate caCertificate;
        try (InputStream input = Files.newInputStream(caPath)) {
            caCertificate = (X509Certificate) certificateFactory.generateCertificate(input);
        }
        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        trustStore.load(null);
        trustStore.setCertificateEntry("openbao-ca", caCertificate);
        TrustManagerFactory trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trustManagers.init(trustStore);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trustManagers.getTrustManagers(), null);
        return context;
    }

    public enum SensitiveField {
        RRN,
        BANK_ACCOUNT,
        ACCOUNT_HOLDER
    }

    private enum Operation {
        ENCRYPT,
        DECRYPT
    }

    private record TokenState(String value, boolean renewable, long refreshAtNanos, long expiresAtNanos) {
        @Override public String toString() { return "TokenState[REDACTED]"; }
    }

    public static final class OpenBaoUnavailableException extends RuntimeException {
        private final String diagnostic;

        public OpenBaoUnavailableException() {
            this("", "INVALID_DATA");
        }

        private OpenBaoUnavailableException(String path, String reason) {
            super("Sensitive-data cryptography is unavailable.");
            // Never retain key names, request data, original exceptions or server messages.
            String stage = path.equals("auth/approle/login") ? "LOGIN"
                    : path.equals("auth/token/renew-self") ? "RENEW"
                    : path.startsWith("transit/encrypt/") ? "ENCRYPT"
                    : path.startsWith("transit/decrypt/") ? "DECRYPT" : "VALIDATION";
            diagnostic = stage + "_" + reason;
        }

        public String diagnostic() { return diagnostic; }
    }
}
