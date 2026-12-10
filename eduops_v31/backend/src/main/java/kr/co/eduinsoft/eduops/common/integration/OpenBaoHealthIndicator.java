package kr.co.eduinsoft.eduops.common.integration;

import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;

@Component("bao")
@ConditionalOnProperty(prefix = "eduops.bao", name = "enabled", havingValue = "true")
public class OpenBaoHealthIndicator implements HealthIndicator {

    private final URI healthUri;
    private final HttpClient httpClient;
    private final Duration timeout;
    private final boolean appRoleCredentialsConfigured;

    public OpenBaoHealthIndicator(EduOpsProperties properties) throws Exception {
        EduOpsProperties.Bao bao = properties.getBao();
        URI baseUri = URI.create(bao.getUrl());
        if (!"https".equalsIgnoreCase(baseUri.getScheme()) || baseUri.getHost() == null
                || baseUri.getUserInfo() != null || baseUri.getQuery() != null || baseUri.getFragment() != null
                || (baseUri.getPath() != null && !baseUri.getPath().isBlank() && !"/".equals(baseUri.getPath()))) {
            throw new IllegalStateException("OpenBao URL must use HTTPS.");
        }
        if (bao.getCaFile() == null || bao.getCaFile().isBlank()
                || bao.getTimeoutMillis() < 1 || bao.getTimeoutMillis() > 30000) {
            throw new IllegalStateException("OpenBao CA and timeout must be configured.");
        }
        this.healthUri = baseUri.resolve("/v1/sys/health");
        this.timeout = Duration.ofMillis(bao.getTimeoutMillis());
        this.appRoleCredentialsConfigured = present(bao.getEncryptionRoleId())
                && present(bao.getEncryptionSecretId())
                && present(bao.getDecryptionRoleId())
                && present(bao.getDecryptionSecretId())
                && present(bao.getAccountKey())
                && present(bao.getHolderKey());
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .sslContext(sslContext(Path.of(bao.getCaFile())))
                .build();
    }

    @Override
    public Health health() {
        if (!appRoleCredentialsConfigured) {
            return Health.down().build();
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(healthUri)
                    .timeout(timeout)
                    .GET()
                    .build();
            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            return response.statusCode() == 200 ? Health.up().build() : Health.down().build();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Health.down().build();
        } catch (Exception ex) {
            return Health.down().build();
        }
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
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
}
