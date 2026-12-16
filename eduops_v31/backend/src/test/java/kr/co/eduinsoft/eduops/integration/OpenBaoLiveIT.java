package kr.co.eduinsoft.eduops.integration;

import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.common.integration.OpenBaoHealthIndicator;
import kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient;
import kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient.OpenBaoUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient.SensitiveField.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Explicitly run by verify-openbao.ps1 against disposable services only.
@SpringBootTest(properties = {
        "spring.config.import=configtree:/fixture/", "eduops.payee.secure.enabled=true",
        // Match application-prod.yml and application-container.yml on a cold TLS connection.
        "eduops.bao.enabled=true", "eduops.bao.ca-file=/fixture/ca.crt", "eduops.bao.timeout-millis=3000",
        "eduops.bao.account-key=payee-account", "eduops.bao.holder-key=payee-holder"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class OpenBaoLiveIT {
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate db;
    @Autowired private PasswordEncoder encoder;
    @Autowired private OpenBaoTransitClient transit;
    @Autowired private OpenBaoHealthIndicator health;
    @Autowired private EduOpsProperties properties;
    @Autowired private ObjectMapper json;

    @Test
    void concurrentAttachmentKeys() throws Exception {
        int workers = 20;
        var client = new OpenBaoTransitClient(properties, json);
        var readiness = new OpenBaoHealthIndicator(properties, client);
        long before = System.nanoTime();
        for (int attempt = 1; attempt <= 3; attempt++) {
            String state = readiness.health().getStatus().getCode();
            System.out.printf("OpenBao readiness attempt=%d status=%s elapsedMs=%d%n",
                    attempt, state, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - before));
            if ("UP".equals(state)) break;
            if (attempt == 3) fail("OpenBao did not become ready");
            Thread.sleep(1000);
        }
        var random = new SecureRandom();
        var failures = new ConcurrentHashMap<String, Integer>();
        try (var pool = Executors.newFixedThreadPool(workers)) {
            for (int round = 1; round <= 3; round++) {
                var ready = new CountDownLatch(workers);
                var start = new CountDownLatch(1);
                var futures = new java.util.ArrayList<java.util.concurrent.Future<Long>>();
                for (int i = 0; i < workers; i++) {
                    futures.add(pool.submit(() -> {
                        byte[] key = new byte[32];
                        byte[] restored = null;
                        try {
                            random.nextBytes(key);
                            UUID id = UUID.randomUUID();
                            ready.countDown();
                            if (!start.await(30, TimeUnit.SECONDS)) throw new AssertionError("Start timeout");
                            long begin = System.nanoTime();
                            try {
                                restored = client.unwrapFileKey(id, client.wrapFileKey(id, key));
                                if (!Arrays.equals(key, restored)) throw new AssertionError("Key mismatch");
                            } catch (OpenBaoUnavailableException ex) {
                                failures.merge(ex.diagnostic(), 1, Integer::sum);
                            }
                            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin);
                        } finally {
                            Arrays.fill(key, (byte) 0);
                            if (restored != null) Arrays.fill(restored, (byte) 0);
                        }
                    }));
                }
                boolean allReady = ready.await(30, TimeUnit.SECONDS);
                start.countDown();
                assertThat(allReady).isTrue();
                long[] times = new long[workers];
                for (int i = 0; i < workers; i++) times[i] = futures.get(i).get(90, TimeUnit.SECONDS);
                Arrays.sort(times);
                System.out.printf("OpenBao round=%d workers=%d p95Ms=%d maxMs=%d cumulativeFailures=%s%n",
                        round, workers, times[18], times[19], failures);
            }
        }
        assertThat(failures).isEmpty();
    }

    @Test
    void separatedRolesAndFieldBinding() throws Exception {
        UUID payee = UUID.randomUUID(), record = UUID.randomUUID();
        var config = new EduOpsProperties();
        var copy = config.getBao();
        var original = properties.getBao();
        BeanUtils.copyProperties(original, copy);
        // Use the same key for both fields to isolate the associated data check.
        copy.setHolderKey(copy.getAccountKey());
        var sharedKey = new OpenBaoTransitClient(config, json);
        long start = System.nanoTime();
        String cipher;
        try {
            cipher = sharedKey.encrypt(payee, record, BANK_ACCOUNT, "fixture");
        } finally {
            System.out.printf("OpenBao first login and encrypt elapsedMs=%d requestTimeoutMs=%d%n",
                    (System.nanoTime() - start) / 1_000_000, copy.getTimeoutMillis());
        }
        assertThat(sharedKey.decrypt(payee, record, BANK_ACCOUNT, cipher)).isEqualTo("fixture");
        assertThatExceptionOfType(OpenBaoUnavailableException.class)
                .isThrownBy(() -> sharedKey.decrypt(payee, record, ACCOUNT_HOLDER, cipher));

        copy.setEncryptionRoleId(original.getDecryptionRoleId());
        copy.setEncryptionSecretId(original.getDecryptionSecretId());
        copy.setDecryptionRoleId(original.getEncryptionRoleId());
        copy.setDecryptionSecretId(original.getEncryptionSecretId());
        var reversed = new OpenBaoTransitClient(config, json);
        assertThatExceptionOfType(OpenBaoUnavailableException.class)
                .isThrownBy(() -> reversed.encrypt(payee, record, BANK_ACCOUNT, "fixture"));
        assertThatExceptionOfType(OpenBaoUnavailableException.class)
                .isThrownBy(() -> reversed.decrypt(payee, record, BANK_ACCOUNT, cipher));
    }

    @Test
    void liveTransitRoundTrip() throws Exception {
        assertThat(health.health().getStatus().getCode()).isEqualTo("UP");
        UUID actor = UUID.randomUUID(), payee = UUID.randomUUID(), revision = UUID.randomUUID();
        db.update("INSERT INTO edu.employee_user(id,login_id,display_name,password_hash,must_change_password) VALUES (?,'bao.fixture','Fixture',?,false)",
                actor, encoder.encode("TestPass!2026#"));
        db.update("INSERT INTO edu.user_role(user_id,role_code) VALUES (?,'FINANCE')", actor);
        db.update("INSERT INTO edu.payee(id,type,legal_name) VALUES (?,'PERSON','Test payee')", payee);
        for (String action : new String[]{"WRITE", "REVEAL"}) {
            db.update("INSERT INTO edu.role_permission(role_code,resource,action) VALUES ('FINANCE','PAYEE_SECURE',?)", action);
            db.update("INSERT INTO edu.payee_secure_access(payee_id,user_id,action,granted_by) VALUES (?,?,?,?)",
                    payee, actor, action, actor);
        }
        var session = (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                .content("""
                        {"loginId":"bao.fixture","password":"TestPass!2026#"}
                        """)).andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        String path = "/api/payees/" + payee + "/secure-info/";
        String body = """
                {"bankName":"Demo","accountNumber":"0000-0012-3400","accountHolder":"가상예금주","reasonCode":"PAYMENT_PREPARATION"}
                """;
        String credentials = """
                {"currentPassword":"TestPass!2026#","reasonCode":"SETTLEMENT_RECONCILIATION"}
                """;
        mvc.perform(put(path + revision).session(session).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isOk());
        String cipher = db.queryForObject("SELECT account_cipher FROM edu.payee_secure WHERE id=?", String.class, revision);
        assertThat(cipher).startsWith("vault:v1:");
        assertThatExceptionOfType(OpenBaoUnavailableException.class)
                .isThrownBy(() -> transit.decrypt(UUID.randomUUID(), revision, BANK_ACCOUNT, cipher));
        assertThatExceptionOfType(OpenBaoUnavailableException.class)
                .isThrownBy(() -> transit.decrypt(payee, UUID.randomUUID(), BANK_ACCOUNT, cipher));
        assertThatExceptionOfType(OpenBaoUnavailableException.class)
                .isThrownBy(() -> transit.decrypt(payee, revision, ACCOUNT_HOLDER, cipher));

        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        UUID attachment = UUID.randomUUID();
        String wrapped = transit.wrapFileKey(attachment, key);
        assertThat(transit.unwrapFileKey(attachment, wrapped)).isEqualTo(key);
        assertThatExceptionOfType(OpenBaoUnavailableException.class)
                .isThrownBy(() -> transit.unwrapFileKey(UUID.randomUUID(), wrapped));

        signal("rotate", "rotated");
        assertThat(transit.encrypt(payee, revision, BANK_ACCOUNT, "fixture")).startsWith("vault:v2:");
        signal("pause", "paused");
        try {
            assertThatThrownBy(() -> transit.wrapFileKey(attachment, key))
                    .isInstanceOfSatisfying(OpenBaoUnavailableException.class, failure -> {
                        System.out.println("OpenBao simulated outage=" + failure.diagnostic());
                        assertThat(failure.diagnostic()).isEqualTo("ENCRYPT_TIMEOUT");
                        assertThat(failure.getMessage()).isEqualTo("Sensitive-data cryptography is unavailable.");
                        assertThat(failure.getCause()).isNull();
                    });
            assertThat(health.health().getStatus().getCode()).isEqualTo("DOWN");
            mvc.perform(put(path + UUID.randomUUID()).session(session).with(csrf()).contentType("application/json").content(body))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("CRYPTO_UNAVAILABLE"));
            mvc.perform(post(path + revision + "/reveal").session(session).with(csrf()).contentType("application/json").content(credentials))
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("CRYPTO_UNAVAILABLE"));
            assertThat(db.queryForObject("SELECT count(*) FROM edu.payee_secure", Integer.class)).isOne();
        } finally {
            signal("resume", "resumed");
        }
        assertThat(health.health().getStatus().getCode()).isEqualTo("UP");
        mvc.perform(post(path + revision + "/reveal").session(session).with(csrf()).contentType("application/json").content(credentials))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.accountNumber").value("000000123400"))
                .andExpect(jsonPath("$.accountHolder").value("가상예금주"));
        assertThat(db.queryForObject("SELECT count(*) FROM edu.audit_event WHERE action='PAYEE_SECURE_REVEAL' AND outcome='FAILURE'",
                Integer.class)).isOne();
        assertThat(db.queryForObject("""
                SELECT count(*) FROM (
                    SELECT to_jsonb(s)::text AS payload FROM edu.payee_secure s
                    UNION ALL SELECT to_jsonb(a)::text FROM edu.audit_event a
                ) x WHERE payload LIKE '%000000123400%' OR payload LIKE '%0000-0012-3400%' OR payload LIKE '%가상예금주%'
                """, Integer.class)).isZero();
    }

    private static void signal(String command, String acknowledgement) throws Exception {
        Files.createFile(Path.of("/fixture", command));
        for (int i = 0; i < 100; i++) {
            if (Files.exists(Path.of("/fixture", acknowledgement))) return;
            Thread.sleep(100);
        }
        fail("OpenBao test fixture did not acknowledge " + command);
    }
}
