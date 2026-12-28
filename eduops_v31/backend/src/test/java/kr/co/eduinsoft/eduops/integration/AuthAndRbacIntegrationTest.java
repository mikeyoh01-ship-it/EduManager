package kr.co.eduinsoft.eduops.integration;

import kr.co.eduinsoft.eduops.common.integration.ClamAvScanner;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.migration.MigrationReviewController;
import kr.co.eduinsoft.eduops.migration.MigrationReviewRunner;
import kr.co.eduinsoft.eduops.platform.PlatformRenewalService;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import kr.co.eduinsoft.eduops.task.EducationTaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"eduops.payment.tax.approved.versions=fixture-v27", "eduops.payee.secure.enabled=true"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthAndRbacIntegrationTest {
    @Test
    void registeredApiAccessAndAuditPrivacy(@Autowired RequestMappingHandlerMapping requestMappingHandlerMapping,
            @org.springframework.beans.factory.annotation.Value("${management.metrics.web.server.max-uri-tags}") int uriLimit)
            throws Exception {
        jdbcTemplate.update("DELETE FROM edu.user_role WHERE user_id = ?", viewerId);
        var session = loginAs("viewer.tester", "TestPass!2026#");
        var auth = java.util.Set.of("GET /api/auth/csrf", "POST /api/auth/login",
                "GET /api/auth/me", "POST /api/auth/logout", "POST /api/auth/change-password");
        var checked = new java.util.HashSet<String>();
        String marker = UUID.randomUUID().toString();
        int writes = 0;
        for (var entry : requestMappingHandlerMapping.getHandlerMethods().entrySet()) {
            var mapping = entry.getKey();
            for (String path : mapping.getPatternValues()) {
                if (!path.startsWith("/api/")) continue;
                var methods = mapping.getMethodsCondition().getMethods();
                assertThat(methods).as(path).isNotEmpty();
                var media = mapping.getConsumesCondition().getConsumableMediaTypes().stream()
                        .findFirst().orElse(MediaType.APPLICATION_JSON);
                for (var verb : methods) {
                    String route = verb + " " + path;
                    assertThat(checked.add(route)).as(route).isTrue();
                    var method = HttpMethod.valueOf(verb.name());
                    String url = path.replaceAll("\\{[^}]+}", marker);
                    if (!method.equals(HttpMethod.GET)) {
                        mockMvc.perform(request(method, url).session(session).contentType(media))
                                .andExpect(status().isForbidden());
                        writes++;
                    }
                    if (route.equals("GET /api/auth/csrf") || route.equals("POST /api/auth/login")) continue;
                    mockMvc.perform(request(method, url).contentType(media).with(csrf()))
                            .andExpect(status().isUnauthorized());
                    if (auth.contains(route)) continue;
                    var handler = entry.getValue();
                    var permission = handler.getMethodAnnotation(RequirePermission.class);
                    if (permission == null) permission = handler.getBeanType().getAnnotation(RequirePermission.class);
                    assertThat(permission).as(route).isNotNull();
                    assertThat(permission.resource()).as(route).isNotBlank();
                    assertThat(permission.action()).as(route).isNotBlank();
                    mockMvc.perform(request(method, url).session(session).contentType(media).with(csrf()))
                            .andExpect(status().isForbidden())
                            .andExpect(header().string("Cache-Control", containsString("no-store")))
                            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
                }
            }
        }
        assertThat(checked).containsAll(auth).contains("GET /api/instructors/{id}/contact");
        var paths = jdbcTemplate.queryForList("""
                SELECT (safe_details->>'method') || ' ' || (safe_details->>'path')
                FROM edu.audit_event WHERE action='ACCESS_DENIED' AND actor_id=?
                """, String.class, viewerId);
        long templates = checked.stream().map(route -> route.substring(route.indexOf(' ') + 1)).distinct().count();
        System.out.printf("API URI templates=%d, server tag limit=%d%n", templates, uriLimit);
        assertThat(templates).as("Allow room for non-API URI tags").isLessThan(uriLimit);
        checked.removeAll(auth);
        assertThat(paths).containsExactlyInAnyOrderElementsOf(checked);
        System.out.printf("API checks: %d permission routes, %d auth routes, %d CSRF checks%n",
                checked.size(), auth.size(), writes);
    }

    @MockitoBean
    private MigrationReviewRunner reviewRunner;

    @Test
    void migrationReviewRequiresSuperAdminCsrfAndUsesAuthenticatedReviewer() throws Exception {
        String path = "/api/admin/migration-review";
        var admin = loginAs("admin.tester", "TestPass!2026#");
        var session = loginAs("super.tester", "TestPass!2026#");
        String batch = "a".repeat(64);
        String request = """
                {"batch":"%s","locator":"1:1:2","revision":1,"decision":"REJECT",
                 "evidenceId":"00000000-0000-4000-8000-000000000001","mapping":null}
                """.formatted(batch);
        var report = objectMapper.readTree("{\"batch\":\"" + batch + "\",\"queue\":[],\"status\":\"HOLD\"}");
        when(reviewRunner.execute(null)).thenReturn(report);
        when(reviewRunner.execute(any(MigrationReviewController.Event.class))).thenAnswer(invocation -> {
            MigrationReviewController.Event event = invocation.getArgument(0);
            assertThat(event.reviewerId()).isEqualTo(superAdminId);
            return report;
        });
        mockMvc.perform(get(path).session(admin)).andExpect(status().isForbidden());
        mockMvc.perform(get(path).session(session)).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(post(path).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(request)).andExpect(status().isForbidden());
        mockMvc.perform(post(path).session(session).contentType(MediaType.APPLICATION_JSON)
                .content(request)).andExpect(status().isForbidden());
        mockMvc.perform(post(path).session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(request.replace("REJECT", "APPROVE"))).andExpect(status().isBadRequest());
        mockMvc.perform(post(path).session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(request)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("HOLD"));
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM edu.audit_event WHERE target_type='MIGRATION' AND target_id=?
                    AND action='MIGRATION_REJECT' AND actor_id=? AND outcome='SUCCESS'
                """, Integer.class, batch, superAdminId)).isEqualTo(1);
    }

    @MockitoBean
    private kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient transit;

    @Test
    void courseEvidenceIsEncryptedScopedAndScannedInBothDirections() throws Exception {
        UUID run = UUID.randomUUID(), org = UUID.randomUUID(), id = UUID.randomUUID();
        var admin = loginAs("admin.tester", "TestPass!2026#");
        var viewer = loginAs("viewer.tester", "TestPass!2026#");
        String path = "/api/attachments", download = path + "/" + id + "/download";
        var stored = java.nio.file.Path.of("target/test-files/course-evidence", id.toString());
        byte[] key = new byte[32];
        when(transit.wrapFileKey(any(), any())).thenAnswer(invocation -> {
            if (!java.nio.file.Files.exists(stored))
                System.arraycopy(invocation.getArgument(1, byte[].class), 0, key, 0, 32);
            return "vault:v1:YWJj";
        });
        when(transit.unwrapFileKey(id, "vault:v1:YWJj")).thenAnswer(invocation -> key.clone());
        var out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2, 2, 1), "png", out);
        byte[] image = out.toByteArray();
        var file = new MockMultipartFile("file", "교육증빙.png", "image/png", image);
        jdbcTemplate.update("INSERT INTO edu.organization(id,name) VALUES (?,?)", org, "Evidence " + org);
        try {
            jdbcTemplate.update("INSERT INTO edu.education_year(business_year) VALUES (2110) ON CONFLICT DO NOTHING");
            jdbcTemplate.update("""
                    INSERT INTO edu.education_season(business_year,season_code,start_date,end_date,sort_order)
                    VALUES (2110,'WINTER',DATE '2110-01-01',DATE '2110-02-28',1) ON CONFLICT DO NOTHING
                    """);
            jdbcTemplate.update("""
                    INSERT INTO edu.course_run(id,organization_id,course_name,business_year,season_code)
                    VALUES (?,?,'Synthetic evidence',2110,'WINTER')
                    """, run, org);
            when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.INFECTED, ClamAvScanner.ScanResult.CLEAN);
            mockMvc.perform(multipart(path).file(file).param("courseRunId", run.toString()).session(admin)
                    .header("Idempotency-Key", id).with(csrf())).andExpect(status().isUnprocessableEntity());
            mockMvc.perform(multipart(path).file(new MockMultipartFile("file","fake.png","image/png",new byte[]{1}))
                    .param("courseRunId", run.toString()).session(admin).header("Idempotency-Key", id).with(csrf()))
                    .andExpect(status().isBadRequest());
            assertThat(stored).doesNotExist();
            for (int attempt = 0; attempt < 2; attempt++)
                mockMvc.perform(multipart(path).file(file).param("courseRunId", run.toString()).session(admin)
                        .header("Idempotency-Key", id).with(csrf())).andExpect(status().isNoContent());
            assertThat(java.nio.file.Files.readAllBytes(stored)).hasSize(image.length + 16);
            mockMvc.perform(get(path).param("courseRunId", run.toString()).session(viewer)).andExpect(status().isNotFound());
            mockMvc.perform(get(download).session(viewer)).andExpect(status().isForbidden());
            mockMvc.perform(get(path).param("courseRunId", run.toString()).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].wrappedDek").doesNotExist())
                    .andExpect(jsonPath("$[0].originalName").value("교육증빙.png"));
            when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.INFECTED, ClamAvScanner.ScanResult.CLEAN);
            mockMvc.perform(get(download).session(admin)).andExpect(status().isUnprocessableEntity());
            assertThat(mockMvc.perform(get(download).session(admin)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray()).isEqualTo(image);
            var bytes = java.nio.file.Files.readAllBytes(stored);
            bytes[0] ^= 1;
            java.nio.file.Files.write(stored, bytes);
            mockMvc.perform(get(download).session(admin)).andExpect(status().isServiceUnavailable());
        } finally {
            java.nio.file.Files.deleteIfExists(stored);
            jdbcTemplate.update("DELETE FROM edu.attachment WHERE id=?", id);
            jdbcTemplate.update("DELETE FROM edu.course_run WHERE id=?", run);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id=?", org);
        }
    }

    @Test
    void accountRegistrationAndRevealRequireSeparateGrantsAndReauthentication() throws Exception {
        UUID payee = UUID.randomUUID(), revision = UUID.randomUUID();
        String path = "/api/payees/" + payee + "/secure-info";
        String account = path + "/" + revision;
        String body = """
                {"bankName":"Demo","accountNumber":"0000-0000","accountHolder":"Synthetic","reasonCode":"PAYMENT_PREPARATION"}
                """;
        jdbcTemplate.update("INSERT INTO edu.payee(id,type,legal_name) VALUES (?, 'PERSON','Synthetic')", payee);
        try {
            jdbcTemplate.update("INSERT INTO edu.role_permission(role_code,resource,action) VALUES ('FINANCE','PAYEE_SECURE','WRITE'),('FINANCE','PAYEE_SECURE','REVEAL')");
            UUID actor = createSeedUser("secure.tester", "Synthetic", "TestPass!2026#", false, "FINANCE");
            var session = loginAs("secure.tester", "TestPass!2026#");
            mockMvc.perform(get(path + "/registration").session(session)).andExpect(status().isForbidden());
            String grant = "INSERT INTO edu.payee_secure_access(payee_id,user_id,action,granted_by) VALUES (?,?,?,?)";
            jdbcTemplate.update(grant, payee, actor, "WRITE", superAdminId);
            mockMvc.perform(get(path + "/registration").session(session)).andExpect(status().isNoContent());
            when(transit.encrypt(any(), any(), any(), any())).thenReturn("vault:v1:YQ==", "vault:v1:Yg==");
            for (int retry = 0; retry < 2; retry++) {
                mockMvc.perform(put(account).session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.revisionNo").value(1));
            }
            mockMvc.perform(get(path + "/revisions").session(session)).andExpect(status().isForbidden());
            jdbcTemplate.update(grant, payee, actor, "REVEAL", superAdminId);
            var listing = mockMvc.perform(get(path + "/revisions").session(session)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(revision.toString()))
                    .andReturn().getResponse().getContentAsString();
            assertThat(listing).doesNotContain("vault:", "Synthetic", "00000000", "Demo");
            String credentials = """
                    {"currentPassword":"TestPass!2026#","reasonCode":"SETTLEMENT_RECONCILIATION"}
                    """;
            mockMvc.perform(post(account + "/reveal").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(credentials.replace("TestPass!2026#", "incorrect"))).andExpect(status().isUnauthorized());
            verify(transit, never()).decrypt(any(), any(), any(), any());
            // A failure on the second field must not expose the first decrypted field.
            when(transit.decrypt(any(), any(), any(), any())).thenReturn("00000000")
                    .thenThrow(new kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient.OpenBaoUnavailableException())
                    .thenReturn("00000000", "Synthetic");
            var unavailable = mockMvc.perform(post(account + "/reveal").session(session).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(credentials))
                    .andExpect(status().isServiceUnavailable()).andReturn().getResponse().getContentAsString();
            assertThat(unavailable).contains("CRYPTO_UNAVAILABLE")
                    .doesNotContain("00000000", "Synthetic", "Demo", "vault:", "TestPass!2026#");
            mockMvc.perform(post(account + "/reveal").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(credentials)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                    .andExpect(jsonPath("$.accountNumber").value("00000000"))
                    .andExpect(jsonPath("$.accountHolder").value("Synthetic"));
            jdbcTemplate.update("DELETE FROM edu.payee_secure_access WHERE payee_id = ? AND action='REVEAL'", payee);
            mockMvc.perform(get(path + "/registration").session(session)).andExpect(status().isNoContent());
            mockMvc.perform(get(path + "/revisions").session(session)).andExpect(status().isForbidden());
            mockMvc.perform(post(account + "/reveal").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(credentials)).andExpect(status().isForbidden());
            verify(transit, times(4)).decrypt(any(), any(), any(), any());
            assertThat(jdbcTemplate.queryForList("""
                    SELECT outcome || ':' || COALESCE(safe_details->>'reason','')
                    FROM edu.audit_event WHERE actor_id=? AND target_id=? AND action='PAYEE_SECURE_REVEAL'
                    """, String.class, actor, revision.toString())).containsExactlyInAnyOrder(
                    "DENIED:REAUTHENTICATION_FAILED", "FAILURE:CRYPTO_UNAVAILABLE",
                    "SUCCESS:", "DENIED:PAYEE_SCOPE_MISSING");
            assertThat(jdbcTemplate.queryForList("""
                    SELECT safe_details::text FROM edu.audit_event WHERE actor_id=? AND target_id=?
                    """, String.class, actor, revision.toString())).allSatisfy(details ->
                    assertThat(details).doesNotContain("0000-0000", "00000000", "Synthetic", "Demo",
                            "vault:", "TestPass!2026#", "incorrect"));
        } finally {
            jdbcTemplate.update("DELETE FROM edu.payee_secure_access WHERE payee_id = ?", payee);
            jdbcTemplate.update("DELETE FROM edu.payee_secure WHERE payee_id = ?", payee);
            jdbcTemplate.update("DELETE FROM edu.payee WHERE id = ?", payee);
            jdbcTemplate.update("DELETE FROM edu.role_permission WHERE role_code='FINANCE' AND resource='PAYEE_SECURE' AND action IN ('WRITE','REVEAL')");
        }
    }

    @MockitoBean
    private ClamAvScanner clamAv;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlatformRenewalService platformRenewals;

    @Autowired
    private EducationTaskService educationTasks;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    private UUID superAdminId;
    private UUID adminId;
    private UUID viewerId;
    private UUID auditorId;

    @BeforeEach
    void resetTestUsers() {
        jdbcTemplate.execute("TRUNCATE edu.audit_event, edu.user_list_preference, edu.user_role, edu.employee_user RESTART IDENTITY CASCADE");
        superAdminId = createSeedUser("super.tester", "슈퍼테스터", "TestPass!2026#", false, "SUPER_ADMIN");
        adminId = createSeedUser("admin.tester", "관리테스터", "TestPass!2026#", false, "ADMIN");
        viewerId = createSeedUser("viewer.tester", "조회테스터", "TestPass!2026#", false, "VIEWER");
        auditorId = createSeedUser("auditor.tester", "감사테스터", "TestPass!2026#", false, "AUDITOR");
    }

    private UUID createSeedUser(String loginId, String displayName, String rawPw, boolean mustChange, String roleCode) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO edu.employee_user (id, login_id, display_name, password_hash, active, must_change_password) VALUES (?, ?, ?, ?, true, ?)",
                id, loginId, displayName, passwordEncoder.encode(rawPw), mustChange
        );
        jdbcTemplate.update("INSERT INTO edu.user_role (user_id, role_code) VALUES (?, ?)", id, roleCode);
        return id;
    }

    private MockHttpSession loginAs(String loginId, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"" + loginId + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @Test
    void excelImportTemplateAndValidationAreRestrictedToSuperAdmin() throws Exception {
        String path = "/api/admin/excel-import/COURSES";
        var admin = loginAs("admin.tester", "TestPass!2026#");
        var superAdmin = loginAs("super.tester", "TestPass!2026#");
        mockMvc.perform(get(path + "/template").session(admin)).andExpect(status().isForbidden());
        mockMvc.perform(get(path + "/template").session(superAdmin))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
        var invalid = new MockMultipartFile("file", "fixture.txt", "text/plain", new byte[]{1});
        mockMvc.perform(multipart(path + "/validate").file(invalid).session(admin).with(csrf()))
                .andExpect(status().isForbidden());
        mockMvc.perform(multipart(path + "/validate").file(invalid).session(superAdmin).with(csrf()))
                .andExpect(status().isUnprocessableEntity());
        String history = "/api/admin/excel-import/history";
        mockMvc.perform(get(history).session(admin)).andExpect(status().isForbidden());
        mockMvc.perform(get(history).session(superAdmin).param("page", "0")).andExpect(status().isBadRequest());
        mockMvc.perform(get(history).session(superAdmin).param("outcome", "UNKNOWN")).andExpect(status().isBadRequest());
        var response = mockMvc.perform(get(history).session(superAdmin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].outcome").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.items[0].actorName").isNotEmpty())
                .andExpect(jsonPath("$.hasNext").value(false)).andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain("fixture.txt", "fileHash", "validationId");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "EDUOPS_TEST_CLAMAV_HOST", matches = ".+")
    void excelImportRequiresCleanVerdictsFromLiveClamAv() throws Exception {
        String path = "/api/admin/excel-import/COURSES";
        var session = loginAs("super.tester", "TestPass!2026#");
        var properties = new EduOpsProperties();
        properties.getClamav().setHost(System.getenv("EDUOPS_TEST_CLAMAV_HOST"));
        String testPort = System.getenv("EDUOPS_TEST_CLAMAV_PORT");
        if (testPort != null) properties.getClamav().setPort(Integer.parseInt(testPort));
        var scanner = new AtomicReference<>(new ClamAvScanner(properties));
        scanner.get().ping();
        doAnswer(call -> scanner.get().scan(call.getArgument(0))).when(clamAv).scan(any());

        byte[] template = mockMvc.perform(get(path + "/template").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        String prefix = "가상 ClamAV 검증 " + UUID.randomUUID();
        var clean = courseWorkbook(template, prefix);
        String job = previewCourseBatch(path, session, clean);

        var marked = new ByteArrayOutputStream();
        marked.write(clean.getBytes());
        marked.write("EDUOPS_CLAMAV_FIXTURE_SIGNATURE_V1".getBytes(StandardCharsets.US_ASCII));
        var detected = new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", marked.toByteArray());
        mockMvc.perform(multipart(path + "/validate").file(detected).session(session).with(csrf()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("파일 보안 검사에서 업로드가 차단되었습니다."));
        mockMvc.perform(multipart(path + "/commit").file(detected).param("validationId", job).session(session).with(csrf()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("파일 보안 검사에서 업로드가 차단되었습니다."));

        var unreachable = new EduOpsProperties();
        unreachable.getClamav().setHost("127.0.0.1");
        unreachable.getClamav().setPort(1);
        scanner.set(new ClamAvScanner(unreachable));
        mockMvc.perform(multipart(path + "/validate").file(clean).session(session).with(csrf()))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("EXCEL_SCAN_UNAVAILABLE"));
        mockMvc.perform(multipart(path + "/commit").file(clean).param("validationId", job).session(session).with(csrf()))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("EXCEL_SCAN_UNAVAILABLE"));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.course_revision WHERE name LIKE ?", Integer.class,
                prefix + "%")).isZero();

        scanner.set(new ClamAvScanner(properties));
        mockMvc.perform(multipart(path + "/commit").file(clean).param("validationId", job).session(session).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.registeredCount").value(2));
    }

    @Test
    void excelEducationRequiresAnUnambiguousActiveOrganizationAndActiveCourse() throws Exception {
        String path = "/api/admin/excel-import/EDUCATION";
        var session = loginAs("super.tester", "TestPass!2026#");
        when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.CLEAN);
        String suffix = UUID.randomUUID().toString();
        String alias = "가상별칭" + suffix;
        String ambiguous = "가상중복기관" + suffix;
        String activeCode = "가상활성과정" + suffix;
        String inactiveCode = "가상비활성과정" + suffix;
        UUID organizationId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?)", organizationId, ambiguous + "별칭대상");
        jdbcTemplate.update("INSERT INTO edu.organization_alias (alias, organization_id) VALUES (?, ?)", alias, organizationId);
        jdbcTemplate.update("INSERT INTO edu.organization (name) VALUES (?),(?)", ambiguous, ambiguous);
        jdbcTemplate.update("INSERT INTO edu.course_master (code, active) VALUES (?, true), (?, false)",
                activeCode, inactiveCode);
        jdbcTemplate.update("""
                INSERT INTO edu.course_revision (course_id, revision_no, name)
                SELECT id, 1, '가상 활성 과정' FROM edu.course_master WHERE code = ?
                """, activeCode);
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2027) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2027, 'WINTER', DATE '2027-01-01', DATE '2027-02-28', 1) ON CONFLICT DO NOTHING
                """);
        byte[] template = mockMvc.perform(get(path + "/template").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(template));
             var output = new ByteArrayOutputStream()) {
            var sheet = workbook.getSheet("업로드");
            String[] organizations = {alias, ambiguous, "미등록기관" + suffix};
            String[] courses = {activeCode, inactiveCode, activeCode};
            for (int i = 0; i < organizations.length; i++) {
                var row = sheet.createRow(i + 1);
                row.createCell(0).setCellValue(2027);
                row.createCell(2).setCellValue(organizations[i]);
                row.createCell(17).setCellValue("동계");
                row.createCell(21).setCellValue(courses[i]);
                row.createCell(22).setCellValue("2027-01-04");
                row.createCell(23).setCellValue("2027-01-05");
            }
            workbook.write(output);
            var file = new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", output.toByteArray());
            mockMvc.perform(multipart(path + "/validate").file(file).session(session).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.errorCount").value(3))
                    .andExpect(jsonPath("$.issues[*].row", contains(3, 3, 4)))
                    .andExpect(jsonPath("$.issues[*].field", contains("기관", "과정코드", "기관")));
        }
    }

    @Test
    void excelCoursesFlagsExistingNamesAndAliases() throws Exception {
        String path = "/api/admin/excel-import/COURSES";
        var session = loginAs("super.tester", "TestPass!2026#");
        when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.CLEAN);
        UUID courseId = UUID.randomUUID();
        String name = "가상 기존 과정 " + courseId;
        String alias = "가상 과정 별칭 " + courseId;
        jdbcTemplate.update("INSERT INTO edu.course_master (id, code, active) VALUES (?, ?, false)", courseId, courseId.toString());
        jdbcTemplate.update("INSERT INTO edu.course_revision (course_id, revision_no, name) VALUES (?, 1, ?)", courseId, name);
        jdbcTemplate.update("INSERT INTO edu.course_alias (course_id, alias) VALUES (?, ?)", courseId, alias);
        byte[] template = mockMvc.perform(get(path + "/template").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(template));
             var output = new ByteArrayOutputStream()) {
            var sheet = workbook.getSheet("업로드");
            String[] names = {" " + name + " ", alias, "신규 과정 " + courseId};
            for (int index = 0; index < names.length; index++) {
                var row = sheet.createRow(index + 1);
                row.createCell(0).setCellValue(names[index]);
                row.createCell(2).setCellValue(8);
                row.createCell(3).setCellValue("대면");
            }
            workbook.write(output);
            var file = new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", output.toByteArray());
            mockMvc.perform(multipart(path + "/validate").file(file).session(session).with(csrf()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.errorCount").value(2))
                    .andExpect(jsonPath("$.issues[*].row", contains(2, 3)))
                    .andExpect(jsonPath("$.issues[*].field", contains("과정명", "과정명")));
        }
    }

    @Test
    void commitsCourseWorkbookOnceAndRollsBackAFailedBatch() throws Exception {
        String path = "/api/admin/excel-import/COURSES";
        var session = loginAs("super.tester", "TestPass!2026#");
        createSeedUser("second-super.tester", "다른 슈퍼테스터", "TestPass!2026#", false, "SUPER_ADMIN");
        var otherSession = loginAs("second-super.tester", "TestPass!2026#");
        when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.CLEAN);
        String prefix = "가상일괄과정 " + UUID.randomUUID();
        byte[] template = mockMvc.perform(get(path + "/template").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var file = courseWorkbook(template, prefix);
        rejectDuplicateExcelRow(path, session, file);
        String job = previewCourseBatch(path, session, file);
        String secondJob = previewCourseBatch(path, session, file);
        String expiredJob = previewCourseBatch(path, session, file);
        mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", job).session(otherSession).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXCEL_VALIDATION_REQUIRED"));
        jdbcTemplate.update("UPDATE edu.course_excel_import SET expires_at = clock_timestamp() WHERE id = ?",
                UUID.fromString(expiredJob));
        mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", expiredJob).session(session).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXCEL_VALIDATION_REQUIRED"));
        var changed = courseWorkbook(template, prefix + " 수정");
        mockMvc.perform(multipart(path + "/commit").file(changed).param("validationId", job).session(session).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXCEL_VALIDATION_REQUIRED"));
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.course_revision WHERE name LIKE ?", Integer.class,
                prefix + "%")).isZero();
        jdbcTemplate.execute("""
                CREATE FUNCTION edu.test_fail_excel_course() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.category = 'fixture-import-rollback' THEN
                        RAISE check_violation USING MESSAGE = 'test rollback';
                    END IF;
                    RETURN NEW;
                END;
                $$
                """);
        try {
            jdbcTemplate.execute("""
                    CREATE TRIGGER test_fail_excel_course BEFORE INSERT ON edu.course_revision
                    FOR EACH ROW EXECUTE FUNCTION edu.test_fail_excel_course()
                    """);
            mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", job).session(session).with(csrf()))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXCEL_COURSE_COMMIT_FAILED"));
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.course_revision WHERE name LIKE ?", Integer.class,
                    prefix + "%")).isZero();
        } finally {
            jdbcTemplate.execute("DROP FUNCTION edu.test_fail_excel_course() CASCADE");
        }
        try (var executor = Executors.newFixedThreadPool(2)) {
            var barrier = new CyclicBarrier(2);
            java.util.concurrent.Callable<Void> commit = () -> {
                barrier.await(10, TimeUnit.SECONDS);
                mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", job).session(session).with(csrf()))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.registeredCount").value(2));
                return null;
            };
            var first = executor.submit(commit);
            var retry = executor.submit(commit);
            first.get(30, TimeUnit.SECONDS);
            retry.get(30, TimeUnit.SECONDS);
        }
        mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", secondJob).session(session).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXCEL_FILE_ALREADY_REGISTERED"));
        String history = "/api/admin/excel-import/history";
        mockMvc.perform(get(history).session(session).param("template", "COURSES").param("outcome", "REGISTERED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].rowCount").value(2));
        mockMvc.perform(get(history).session(session).param("outcome", "COMMIT_FAILED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(5));
        mockMvc.perform(get(history).session(session).param("template", "BOOKS"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.course_revision WHERE name LIKE ?", Integer.class,
                prefix + "%")).isEqualTo(2);
    }

    @Test
    void registersCourseWorkbookOnlyOnceWhenTwoValidationsCommitConcurrently() throws Exception {
        String path = "/api/admin/excel-import/COURSES";
        var session = loginAs("super.tester", "TestPass!2026#");
        when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.CLEAN);
        String prefix = "동시검증 가상과정 " + UUID.randomUUID();
        byte[] template = mockMvc.perform(get(path + "/template").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var file = courseWorkbook(template, prefix);
        String firstJob = previewCourseBatch(path, session, file);
        String secondJob = previewCourseBatch(path, session, file);
        assertThat(firstJob).isNotEqualTo(secondJob);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var barrier = new CyclicBarrier(2);
            var requests = List.of(firstJob, secondJob).stream().map(job -> executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", job)
                        .session(session).with(csrf())).andReturn().getResponse();
            })).toList();
            var first = requests.get(0).get(30, TimeUnit.SECONDS);
            var second = requests.get(1).get(30, TimeUnit.SECONDS);
            assertThat(List.of(first.getStatus(), second.getStatus())).containsExactlyInAnyOrder(200, 409);
            var accepted = first.getStatus() == 200 ? first : second;
            var rejected = first.getStatus() == 409 ? first : second;
            assertThat(objectMapper.readTree(accepted.getContentAsByteArray()).get("registeredCount").asInt()).isEqualTo(2);
            assertThat(objectMapper.readTree(rejected.getContentAsByteArray()).get("code").asText())
                    .isEqualTo("EXCEL_FILE_ALREADY_REGISTERED");
        }

        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.course_revision WHERE name LIKE ?", Integer.class,
                prefix + "%")).isEqualTo(2);
    }

    private String previewCourseBatch(String path, MockHttpSession session, MockMultipartFile file) throws Exception {
        var response = mockMvc.perform(multipart(path + "/validate").file(file).session(session).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.errorCount").value(0))
                .andExpect(jsonPath("$.validationId").isString()).andReturn().getResponse();
        return objectMapper.readTree(response.getContentAsByteArray()).get("validationId").asText();
    }

    private void rejectDuplicateExcelRow(String path, MockHttpSession session, MockMultipartFile file) throws Exception {
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(file.getInputStream())) {
            var sheet = workbook.getSheet("업로드");
            int duplicate = sheet.getLastRowNum() + 1;
            sheet.createRow(duplicate).copyRowFrom(sheet.getRow(1), new org.apache.poi.ss.usermodel.CellCopyPolicy());
            var bytes = new ByteArrayOutputStream();
            workbook.write(bytes);
            var repeated = new MockMultipartFile("file", "duplicate.xlsx", "application/octet-stream", bytes.toByteArray());
            mockMvc.perform(multipart(path + "/validate").file(repeated).session(session).with(csrf()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.errorCount").value(1))
                    .andExpect(jsonPath("$.issues[0].row").value(duplicate + 1))
                    .andExpect(jsonPath("$.issues[0].message").value("이 파일의 2행과 내용이 중복됩니다."))
                    .andExpect(jsonPath("$.validationId").doesNotExist());
        }
    }

    private void verifyRollbackAndRetry(String path, MockHttpSession session, MockMultipartFile file,
                                        String job, int rows) throws Exception {
        String template = path.substring(path.lastIndexOf('/') + 1);
        rejectDuplicateExcelRow(path, session, file);
        String otherJob = previewCourseBatch(path, session, file);
        String registered = "SELECT count(*) FROM edu.excel_import_history WHERE template=? AND outcome='REGISTERED'";
        String failed = "SELECT count(*) FROM edu.excel_import_history WHERE template=? AND outcome='COMMIT_FAILED'";
        int priorFailures = jdbcTemplate.queryForObject(failed, Integer.class, template);
        String counts = """
                SELECT (SELECT count(*) FROM edu.instructor) AS instructors,
                       (SELECT count(*) FROM edu.platform_contract) AS contracts,
                       (SELECT count(*) FROM edu.course_run) AS runs,
                       (SELECT count(*) FROM edu.book_order) AS orders,
                       (SELECT count(*) FROM edu.book_order_item) AS items,
                       (SELECT count(*) FROM edu.instructor_payment) AS payments
                """;
        var before = jdbcTemplate.queryForMap(counts);
        // Fail after all business writes and the batch completion update.
        jdbcTemplate.execute("""
                CREATE FUNCTION edu.test_fail_excel_receipt() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    RAISE check_violation USING MESSAGE = 'fixture receipt failure';
                END;
                $$;
                CREATE TRIGGER test_fail_excel_receipt BEFORE INSERT ON edu.excel_import_history
                FOR EACH ROW WHEN (NEW.outcome = 'REGISTERED') EXECUTE FUNCTION edu.test_fail_excel_receipt()
                """);
        try {
            mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", job).session(session).with(csrf()))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(
                            template.equals("INSTRUCTORS") ? "EXCEL_INSTRUCTOR_COMMIT_FAILED" : "EXCEL_BATCH_COMMIT_FAILED"));
            assertThat(jdbcTemplate.queryForMap(counts)).isEqualTo(before);
            assertThat(jdbcTemplate.queryForObject("SELECT registered_count IS NULL FROM edu.excel_import_batch WHERE id=?",
                    Boolean.class, UUID.fromString(job))).isTrue();
            assertThat(jdbcTemplate.queryForObject(registered, Integer.class, template)).isZero();
            assertThat(jdbcTemplate.queryForObject(failed, Integer.class, template)).isEqualTo(priorFailures + 1);
        } finally {
            jdbcTemplate.execute("DROP FUNCTION edu.test_fail_excel_receipt() CASCADE");
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", job).session(session).with(csrf()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.registeredCount").value(rows));
        }
        mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", otherJob).session(session).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXCEL_FILE_ALREADY_REGISTERED"));
        assertThat(jdbcTemplate.queryForObject(registered, Integer.class, template)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM edu.audit_event WHERE target_type='EXCEL_IMPORT' AND target_id=?
                AND outcome='SUCCESS' AND action=?
                """, Integer.class, job, "EXCEL_" + template + "_COMMIT")).isEqualTo(1);
    }

    private static MockMultipartFile courseWorkbook(byte[] template, String prefix) throws Exception {
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(template));
             var output = new ByteArrayOutputStream()) {
            var sheet = workbook.getSheet("업로드");
            for (int rowIndex = 1; rowIndex <= 2; rowIndex++) {
                var row = sheet.createRow(rowIndex);
                row.createCell(0).setCellValue(prefix + " " + rowIndex);
                if (rowIndex == 2) row.createCell(1).setCellValue("fixture-import-rollback");
                row.createCell(2).setCellValue(8);
                row.createCell(3).setCellValue("대면");
            }
            workbook.write(output);
            return new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", output.toByteArray());
        }
    }

    @Test
    void registersInstructorWorkbookAndDetectsExistingNameAndSkill() throws Exception {
        String path = "/api/admin/excel-import/INSTRUCTORS";
        var session = loginAs("super.tester", "TestPass!2026#");
        when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.CLEAN);
        String name = "가상강사 " + UUID.randomUUID();
        byte[] template = mockMvc.perform(get(path + "/template").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(template))) {
            var row = workbook.getSheet("업로드").createRow(1);
            row.createCell(0).setCellValue(name);
            row.createCell(1).setCellValue("자료분석");
            row.createCell(2).setCellValue("통계, 엑셀");
            var bytes = new ByteArrayOutputStream();
            workbook.write(bytes);
            var file = new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", bytes.toByteArray());
            String job = previewCourseBatch(path, session, file);
            verifyRollbackAndRetry(path, session, file, job, 1);
            assertThat(jdbcTemplate.queryForList("""
                    SELECT s.skill FROM edu.instructor_skill s JOIN edu.instructor i ON i.id = s.instructor_id
                    WHERE i.name = ?
                    """, String.class, name)).containsExactlyInAnyOrder("통계", "엑셀");
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.instructor WHERE name = ?", Integer.class, name))
                    .isEqualTo(1);
            row.createCell(3).setCellValue("서울");
            bytes.reset();
            workbook.write(bytes);
            var updated = new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", bytes.toByteArray());
            mockMvc.perform(multipart(path + "/validate").file(updated).session(session).with(csrf()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.errorCount").value(1))
                    .andExpect(jsonPath("$.issues[0].field").value("강사명"));
        }
    }

    @Test
    void registersPlatformWorkbookAndDetectsAnExistingContractAcrossOrganizationNames() throws Exception {
        String path = "/api/admin/excel-import/PLATFORM";
        var session = loginAs("super.tester", "TestPass!2026#");
        when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.CLEAN);
        UUID org = UUID.randomUUID();
        String name = "가상 플랫폼 기관 " + org;
        String alias = "가상 플랫폼 별칭 " + org;
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?)", org, name);
        jdbcTemplate.update("INSERT INTO edu.organization_alias (alias, organization_id) VALUES (?, ?)", alias, org);
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2027) ON CONFLICT DO NOTHING");
        byte[] template = mockMvc.perform(get(path + "/template").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(template))) {
            var row = workbook.getSheet("업로드").createRow(1);
            row.createCell(0).setCellValue(2027);
            row.createCell(1).setCellValue(alias);
            row.createCell(2).setCellValue("가상 LMS");
            row.createCell(3).setCellValue("2027-01-01 ~ 2027-12-31");
            row.createCell(4).setCellValue("10,000");
            var bytes = new ByteArrayOutputStream();
            workbook.write(bytes);
            var file = new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", bytes.toByteArray());
            String job = previewCourseBatch(path, session, file);
            verifyRollbackAndRetry(path, session, file, job, 1);
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.platform_contract WHERE organization_id = ?",
                    Integer.class, org)).isEqualTo(1);
            assertThat(jdbcTemplate.queryForObject("SELECT revenue FROM edu.platform_contract WHERE organization_id = ?",
                    java.math.BigDecimal.class, org)).isEqualByComparingTo("10000");
            row.getCell(1).setCellValue(name);
            bytes.reset();
            workbook.write(bytes);
            mockMvc.perform(multipart(path + "/validate")
                            .file(new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", bytes.toByteArray()))
                            .session(session).with(csrf()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.errorCount").value(1))
                    .andExpect(jsonPath("$.issues[0].field").value("서비스"));
        }
    }

    @Test
    void revalidatesEducationWorkbookReferencesAndRegistersCurrentRevisionWithFinance() throws Exception {
        String path = "/api/admin/excel-import/EDUCATION";
        var session = loginAs("super.tester", "TestPass!2026#");
        when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.CLEAN);
        UUID org = UUID.randomUUID();
        UUID course = UUID.randomUUID();
        UUID revision = UUID.randomUUID();
        String organization = "가상 교육 기관 " + org;
        String code = "가상 교육 과정 " + course;
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?)", org, organization);
        jdbcTemplate.update("INSERT INTO edu.course_master (id, code) VALUES (?, ?)", course, code);
        jdbcTemplate.update("INSERT INTO edu.course_revision (course_id, revision_no, name) VALUES (?, 1, '이전 과정')", course);
        jdbcTemplate.update("INSERT INTO edu.course_revision (id, course_id, revision_no, name) VALUES (?, ?, 2, '최신 과정')",
                revision, course);
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2027) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2027, 'WINTER', DATE '2027-01-01', DATE '2027-02-28', 1) ON CONFLICT DO NOTHING
                """);
        byte[] template = mockMvc.perform(get(path + "/template").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(template))) {
            var row = workbook.getSheet("업로드").createRow(1);
            row.createCell(0).setCellValue(2027);
            row.createCell(2).setCellValue(organization);
            row.createCell(3).setCellValue("오전");
            row.createCell(4).setCellValue(12);
            row.createCell(7).setCellValue("10,000");
            row.createCell(17).setCellValue("동계");
            row.createCell(21).setCellValue(code);
            row.createCell(22).setCellValue("2027-01-04");
            row.createCell(23).setCellValue("2027-01-05");
            var bytes = new ByteArrayOutputStream();
            workbook.write(bytes);
            var file = new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", bytes.toByteArray());
            String originalJob = previewCourseBatch(path, session, file);
            jdbcTemplate.update("UPDATE edu.course_master SET active = false WHERE id = ?", course);
            mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", originalJob).session(session).with(csrf()))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EXCEL_REVALIDATION_FAILED"));
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.course_run WHERE organization_id = ?",
                    Integer.class, org)).isZero();
            mockMvc.perform(multipart(path + "/validate").file(file).session(session).with(csrf()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.errorCount").value(1))
                    .andExpect(jsonPath("$.issues[0].field").value("과정코드"));
            jdbcTemplate.update("UPDATE edu.course_master SET active = true WHERE id = ?", course);
            String job = previewCourseBatch(path, session, file);
            verifyRollbackAndRetry(path, session, file, job, 1);
            assertThat(jdbcTemplate.queryForObject("SELECT revision_id FROM edu.course_run WHERE organization_id = ?",
                    UUID.class, org)).isEqualTo(revision);
            assertThat(jdbcTemplate.queryForObject("SELECT revenue FROM edu.course_run WHERE organization_id = ?",
                    java.math.BigDecimal.class, org)).isEqualByComparingTo("10000");
            row.getCell(17).setCellValue("WINTER");
            bytes.reset();
            workbook.write(bytes);
            mockMvc.perform(multipart(path + "/validate")
                            .file(new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", bytes.toByteArray()))
                            .session(session).with(csrf()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.errorCount").value(1))
                    .andExpect(jsonPath("$.issues[0].field").value("과정코드"));
        }
    }

    @Test
    void registersBookWorkbookAsDraftAndRejectsAnExistingOrderLine() throws Exception {
        String path = "/api/admin/excel-import/BOOKS";
        var session = loginAs("super.tester", "TestPass!2026#");
        when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.CLEAN);
        UUID org = UUID.randomUUID();
        UUID book = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        String organization = "가상 교재 기관 " + org;
        String title = "가상 도서 " + book;
        String supplier = "가상 공급처 " + book;
        String courseName = "가상 교재 교육 " + run;
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?)", org, organization);
        jdbcTemplate.update("INSERT INTO edu.book (id, title) VALUES (?, ?)", book, title);
        jdbcTemplate.update("INSERT INTO edu.supplier (name) VALUES (?)", supplier);
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2027) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, sort_order)
                VALUES (2027, 'UNCLASSIFIED', 5) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("""
                INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code)
                VALUES (?, ?, ?, 2027, 'UNCLASSIFIED')
                """, run, org, courseName);
        byte[] template = mockMvc.perform(get(path + "/template").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(template))) {
            var row = workbook.getSheet("업로드").createRow(1);
            row.createCell(0).setCellValue(2027);
            row.createCell(1).setCellValue(courseName);
            row.createCell(2).setCellValue(organization);
            row.createCell(3).setCellValue(title);
            row.createCell(4).setCellValue(12);
            row.createCell(5).setCellValue("2027-01-05");
            row.createCell(6).setCellValue(supplier);
            row.createCell(7).setCellValue("10,000");
            var bytes = new ByteArrayOutputStream();
            workbook.write(bytes);
            var file = new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", bytes.toByteArray());
            String job = previewCourseBatch(path, session, file);
            verifyRollbackAndRetry(path, session, file, job, 1);
            assertThat(jdbcTemplate.queryForObject("SELECT status FROM edu.book_order WHERE organization_id = ?",
                    String.class, org)).isEqualTo("DRAFT");
            assertThat(jdbcTemplate.queryForObject("SELECT run_id FROM edu.book_order WHERE organization_id = ?",
                    UUID.class, org)).isEqualTo(run);
            assertThat(jdbcTemplate.queryForObject("SELECT amount FROM edu.book_order_item WHERE book_id = ?",
                    java.math.BigDecimal.class, book)).isEqualByComparingTo("120000");
            row.createCell(10).setCellValue("다른 비고");
            bytes.reset();
            workbook.write(bytes);
            mockMvc.perform(multipart(path + "/validate")
                            .file(new MockMultipartFile("file", "fixture.xlsx", "application/octet-stream", bytes.toByteArray()))
                            .session(session).with(csrf()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.errorCount").value(1))
                    .andExpect(jsonPath("$.issues[0].field").value("도서명"));
        }
    }

    @Test
    void instructorMasterProtectsContactAndSupportsRetriesAndVersionedUpdates() throws Exception {
        String endpoint = "/api/instructors";
        var admin = loginAs("admin.tester", "TestPass!2026#");
        var viewer = loginAs("viewer.tester", "TestPass!2026#");
        UUID key = UUID.randomUUID();
        String profile = """
                {"name":"가상 강사","primarySkill":"교육","skills":["업무통계","업무통계"]}
                """;

        mockMvc.perform(get(endpoint)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(endpoint).session(viewer).with(csrf()).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(profile))
                .andExpect(status().isForbidden());
        var created = mockMvc.perform(post(endpoint).session(admin).with(csrf()).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(profile))
                .andExpect(status().isCreated()).andReturn();
        String id = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asString();
        mockMvc.perform(post(endpoint).session(admin).with(csrf()).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(profile))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(id));

        jdbcTemplate.update("UPDATE edu.instructor SET email = 'fixture@example.test' WHERE id = ?", UUID.fromString(id));
        mockMvc.perform(get(endpoint).session(viewer).param("keyword", "업무통계"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.rows[0].id").value(id))
                .andExpect(jsonPath("$.rows[0].skills[0]").value("업무통계"))
                .andExpect(jsonPath("$.rows[0].skills.length()").value(1))
                .andExpect(jsonPath("$.rows[0].email").doesNotExist());

        String update = """
                {"version":0,"active":false,"profile":{"name":"가상 강사","skills":[]}}
                """;
        mockMvc.perform(patch(endpoint + "/" + id).session(viewer).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch(endpoint + "/" + id).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isNoContent());
        mockMvc.perform(patch(endpoint + "/" + id).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isConflict());
        mockMvc.perform(get(endpoint).session(viewer).param("active", "false").param("keyword", "가상 강사"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].version").value(1))
                .andExpect(jsonPath("$.rows[0].skills").isEmpty());
        assertThat(jdbcTemplate.queryForObject("SELECT email FROM edu.instructor WHERE id = ?", String.class,
                UUID.fromString(id))).isEqualTo("fixture@example.test");
    }

    @Test
    void instructorContactsRequireSeparatePermissionAndNeverEnterListOrAuditDetails() throws Exception {
        UUID instructor = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO edu.instructor (id, name, phone, email)
                VALUES (?, '연락처 가상 강사', '02-000-0000', 'old@example.test')
                """, instructor);
        createSeedUser("contact.staff", "가상 담당자", "TestPass!2026#", false, "STAFF");
        var staff = loginAs("contact.staff", "TestPass!2026#");
        var admin = loginAs("admin.tester", "TestPass!2026#");
        String endpoint = "/api/instructors/" + instructor + "/contact";
        String patchBody = """
                {"version":0,"phone":"02-000-0001","email":"new@example.test"}
                """;

        mockMvc.perform(get(endpoint).session(staff))
                .andExpect(status().isForbidden())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        mockMvc.perform(patch(endpoint).session(staff).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(patchBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(endpoint).session(admin))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.email").value("old@example.test"));
        mockMvc.perform(patch(endpoint).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(patchBody))
                .andExpect(status().isNoContent());
        mockMvc.perform(patch(endpoint).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(patchBody))
                .andExpect(status().isConflict());
        mockMvc.perform(get(endpoint).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("02-000-0001"))
                .andExpect(jsonPath("$.email").value("new@example.test"))
                .andExpect(jsonPath("$.version").value(1));
        mockMvc.perform(get("/api/instructors").session(admin).param("keyword", "연락처 가상 강사"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].id").value(instructor.toString()))
                .andExpect(jsonPath("$.rows[0].phone").doesNotExist())
                .andExpect(jsonPath("$.rows[0].email").doesNotExist());
        assertThat(jdbcTemplate.queryForList("""
                SELECT safe_details::text FROM edu.audit_event WHERE target_id = ?
                  AND action IN ('INSTRUCTOR_CONTACT_READ', 'INSTRUCTOR_CONTACT_UPDATE')
                """, String.class, instructor.toString()))
                .hasSize(3)
                .allMatch(details -> !details.contains("example.test") && !details.contains("02-000"));
        mockMvc.perform(patch(endpoint).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1,\"phone\":null,\"email\":null}"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get(endpoint).session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").doesNotExist())
                .andExpect(jsonPath("$.email").doesNotExist());
    }

    @Test
    void instructorScheduleHonorsOrganizationScopeAndShowsUnscheduledAssignments() throws Exception {
        UUID instructor = UUID.randomUUID();
        UUID visibleOrg = UUID.randomUUID();
        UUID hiddenOrg = UUID.randomUUID();
        UUID visibleRun = UUID.randomUUID();
        UUID unscheduledRun = UUID.randomUUID();
        UUID hiddenRun = UUID.randomUUID();
        UUID assignment = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        UUID removedSession = UUID.randomUUID();

        jdbcTemplate.update("INSERT INTO edu.instructor (id, name, active) VALUES (?, '가상 일정 강사', false)", instructor);
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '가상 허용 기관'), (?, '가상 범위 밖 기관')",
                visibleOrg, hiddenOrg);
        jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", viewerId, visibleOrg);
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("""
                INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code)
                VALUES (?, ?, '회차 있는 가상 과정', 2026, 'WINTER'), (?, ?, '미배정 가상 과정', 2026, 'WINTER'),
                       (?, ?, '범위 밖 가상 과정', 2026, 'WINTER')
                """, visibleRun, visibleOrg, unscheduledRun, visibleOrg, hiddenRun, hiddenOrg);
        jdbcTemplate.update("""
                INSERT INTO edu.assignment (id, run_id, instructor_id, fee_unit)
                VALUES (?, ?, ?, 'TOTAL'), (gen_random_uuid(), ?, ?, 'TOTAL'), (gen_random_uuid(), ?, ?, 'TOTAL')
                """, assignment, visibleRun, instructor, unscheduledRun, instructor, hiddenRun, instructor);
        jdbcTemplate.update("""
                INSERT INTO edu.course_session (id, run_id, start_at, end_at, title, deleted_at)
                VALUES (?, ?, TIMESTAMPTZ '2026-01-15 09:00+09', TIMESTAMPTZ '2026-01-15 10:00+09', '가상 첫 회차', NULL),
                       (?, ?, TIMESTAMPTZ '2026-01-16 09:00+09', TIMESTAMPTZ '2026-01-16 10:00+09', '삭제된 회차', now())
                """, session, visibleRun, removedSession, visibleRun);
        jdbcTemplate.update("INSERT INTO edu.session_assignment (session_id, assignment_id) VALUES (?, ?), (?, ?)",
                session, assignment, removedSession, assignment);

        String endpoint = "/api/instructors/" + instructor + "/schedule";
        var viewer = loginAs("viewer.tester", "TestPass!2026#");
        mockMvc.perform(get(endpoint).session(viewer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(2))
                .andExpect(jsonPath("$.rows[0].sessionId").value(session.toString()))
                .andExpect(jsonPath("$.rows[0].sessionTitle").value("가상 첫 회차"))
                .andExpect(jsonPath("$.rows[1].courseName").value("미배정 가상 과정"))
                .andExpect(jsonPath("$.rows[1].sessionId").doesNotExist());
        mockMvc.perform(get(endpoint).session(viewer).param("page", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows").isEmpty());
        mockMvc.perform(get(endpoint).session(loginAs("admin.tester", "TestPass!2026#")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(3));
        mockMvc.perform(get(endpoint).session(loginAs("auditor.tester", "TestPass!2026#")))
                .andExpect(status().isForbidden());
    }

    @Test
    void importsPaymentDraftsOnlyForEligibleIdentifiersAndRollsBackFailedBatch() throws Exception {
        UUID org = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        UUID instructor = UUID.randomUUID();
        UUID payee = UUID.randomUUID();
        UUID unassigned = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '가상 지급 업로드 기관')", org);
        jdbcTemplate.update("INSERT INTO edu.instructor (id, name) VALUES (?, '가상 지급 업로드 강사')", instructor);
        jdbcTemplate.update("""
                INSERT INTO edu.payee (id, instructor_id, type, legal_name)
                VALUES (?, ?, 'PERSON', '가상 지급 업로드 대상'), (?, NULL, 'PERSON', '가상 미배정 대상')
                """, payee, instructor, unassigned);
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("""
                INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code)
                VALUES (?, ?, '가상 지급 업로드 과정', 2026, 'WINTER')
                """, run, org);
        jdbcTemplate.update("""
                INSERT INTO edu.assignment (id, run_id, instructor_id, fee_unit)
                VALUES (gen_random_uuid(), ?, ?, 'TOTAL')
                """, run, instructor);
        when(clamAv.scan(any())).thenReturn(ClamAvScanner.ScanResult.CLEAN);
        String path = "/api/admin/excel-import/PAYMENTS";
        var session = loginAs("super.tester", "TestPass!2026#");
        var admin = loginAs("admin.tester", "TestPass!2026#");
        mockMvc.perform(get(path + "/identifiers").session(admin)).andExpect(status().isForbidden());
        byte[] identifiers = mockMvc.perform(get(path + "/identifiers").session(session))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsByteArray();
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(identifiers))) {
            assertThat(workbook.getSheetAt(0)).anySatisfy(row -> {
                assertThat(row.getCell(0).getStringCellValue()).isEqualTo(run.toString());
                assertThat(row.getCell(1).getStringCellValue()).isEqualTo(payee.toString());
            }).noneSatisfy(row -> assertThat(row.getCell(1).getStringCellValue()).isEqualTo(unassigned.toString()));
        }
        byte[] template = mockMvc.perform(get(path + "/template").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var invalid = paymentWorkbook(template, run, payee, unassigned);
        mockMvc.perform(multipart(path + "/validate").file(invalid).session(session).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.issues[0].row").value(3))
                .andExpect(jsonPath("$.issues[0].field").value("지급대상 ID"))
                .andExpect(jsonPath("$.validationId").doesNotExist());
        var file = paymentWorkbook(template, run, payee, payee);
        String job = previewCourseBatch(path, session, file);
        jdbcTemplate.update("UPDATE edu.payee SET active = false WHERE id = ?", payee);
        mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", job).session(session).with(csrf()))
                .andExpect(status().isConflict());
        jdbcTemplate.update("UPDATE edu.payee SET active = true WHERE id = ?", payee);
        jdbcTemplate.execute("""
                CREATE FUNCTION edu.test_fail_excel_payment() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF NEW.purpose = '가상 지급 2' THEN
                        RAISE check_violation USING MESSAGE = 'test rollback';
                    END IF;
                    RETURN NEW;
                END;
                $$;
                CREATE TRIGGER test_fail_excel_payment BEFORE INSERT ON edu.instructor_payment
                FOR EACH ROW EXECUTE FUNCTION edu.test_fail_excel_payment();
                """);
        try {
            mockMvc.perform(multipart(path + "/commit").file(file).param("validationId", job).session(session).with(csrf()))
                    .andExpect(status().isConflict());
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.instructor_payment WHERE run_id = ?",
                    Integer.class, run)).isZero();
        } finally {
            jdbcTemplate.execute("DROP TRIGGER test_fail_excel_payment ON edu.instructor_payment; DROP FUNCTION edu.test_fail_excel_payment()");
        }
        verifyRollbackAndRetry(path, session, file, job, 2);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) FROM edu.instructor_payment
                WHERE run_id = ? AND payee_id = ? AND status = 'DRAFT' AND tax_mode = 'REVIEW' AND paid_at IS NULL
                """, Integer.class, run, payee)).isEqualTo(2);
        var reexported = paymentWorkbook(template, run, payee, payee, true);
        mockMvc.perform(multipart(path + "/validate").file(reexported).session(session).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.errorCount").value(2));
    }

    private static MockMultipartFile paymentWorkbook(byte[] template, UUID run, UUID firstPayee, UUID secondPayee)
            throws IOException {
        return paymentWorkbook(template, run, firstPayee, secondPayee, false);
    }

    private static MockMultipartFile paymentWorkbook(byte[] template, UUID run, UUID firstPayee, UUID secondPayee,
                                                      boolean includeYear) throws IOException {
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new ByteArrayInputStream(template));
             var output = new ByteArrayOutputStream()) {
            var sheet = workbook.getSheetAt(0);
            for (int i = 1; i <= 2; i++) {
                var row = sheet.createRow(i);
                row.createCell(4).setCellValue("가상 지급 " + i);
                row.createCell(8).setCellValue(10000);
                row.createCell(18).setCellValue(run.toString());
                row.createCell(19).setCellValue((i == 1 ? firstPayee : secondPayee).toString());
                if (includeYear) {
                    row.createCell(0).setCellValue(2026);
                    row.createCell(9).setCellValue(0);
                    row.createCell(17).setCellValue("가상 비고 수정");
                }
            }
            workbook.write(output);
            return new MockMultipartFile("file", "payments.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", output.toByteArray());
        }
    }

    @Test
    void instructorPaymentWorkflowSeparatesApprovalAndProtectsReviewedVersion() throws Exception {
        UUID org = UUID.randomUUID();
        UUID payee = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID requesterId = createSeedUser("workflow.requester", "가상 지급 요청자", "TestPass!2026#", false, "STAFF");
        UUID financeId = createSeedUser("workflow.finance", "가상 재무 검토자", "TestPass!2026#", false, "FINANCE");
        UUID approverId = createSeedUser("workflow.approver", "가상 지급 승인자", "TestPass!2026#", false, "APPROVER");
        jdbcTemplate.update("INSERT INTO edu.user_role (user_id, role_code) VALUES (?, 'APPROVER')", requesterId);
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '가상 지급 승인 기관')", org);
        UUID run = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code,
                    status, revenue, contracted_instructor_fee)
                VALUES (?, ?, '가상 지급 대조 교육', 2026, 'WINTER', 'CONFIRMED', 300000, 120000)
                """, run, org);
        jdbcTemplate.update("INSERT INTO edu.payee (id, type, legal_name) VALUES (?, 'PERSON', '가상 검토 지급대상')", payee);
        for (UUID actor : List.of(requesterId, financeId, approverId)) {
            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", actor, org);
        }
        jdbcTemplate.update("""
                INSERT INTO edu.instructor_payment
                    (id, organization_id, payee_id, business_year, season_code, purpose, tax_mode,
                     tax_rule_version, base_fee, net_expected, requested_by, run_id)
                VALUES (?, ?, ?, 2026, 'WINTER', '가상 지급 원본', 'PERSON_33', 'fixture-v27', 100, 99, ?, ?)
                """, id, org, payee, requesterId, run);

        jdbcTemplate.update("INSERT INTO edu.role_permission (role_code, resource, action) VALUES ('FINANCE', 'PAYEE_SECURE', 'LINK')");

        try {
            var requester = loginAs("workflow.requester", "TestPass!2026#");
            var finance = loginAs("workflow.finance", "TestPass!2026#");
            var approver = loginAs("workflow.approver", "TestPass!2026#");
            var secondApprover = loginAs("workflow.approver", "TestPass!2026#");
            verifyTaxExamples(org, payee, requesterId, finance);
            String path = "/api/instructor-payments/" + id;
            String edit = """
                    {"version":0,"purpose":"가상 지급 수정","amounts":{"baseFee":"120000"}}
                    """;
            mockMvc.perform(patch(path).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(edit))
                    .andExpect(status().isNoContent());
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT tax_mode = 'REVIEW' AND tax_rule_version IS NULL AND net_expected IS NULL
                    FROM edu.instructor_payment WHERE id = ?
                    """, Boolean.class, id)).isTrue();
            assertThat(postBookPayment(path + "/submit", finance, UUID.randomUUID(), "{\"version\":1}")
                    .getResponse().getStatus()).isEqualTo(403);
            UUID submitKey = UUID.randomUUID();
            assertThat(postBookPayment(path + "/submit", requester, submitKey, "{\"version\":1}")
                    .getResponse().getStatus()).isEqualTo(200);
            assertThat(postBookPayment(path + "/submit", requester, submitKey, "{\"version\":1}")
                    .getResponse().getStatus()).isEqualTo(200);
            assertThat(postBookPayment(path + "/approve", approver, UUID.randomUUID(), "{\"version\":2}")
                    .getResponse().getStatus()).isEqualTo(409);
            assertThat(postBookPayment(path + "/review", finance, UUID.randomUUID(), "{\"version\":2}")
                    .getResponse().getStatus()).isEqualTo(200);
            assertThat(postBookPayment(path + "/approve", requester, UUID.randomUUID(), "{\"version\":3}")
                    .getResponse().getStatus()).isEqualTo(403);
            var unverified = postBookPayment(path + "/approve", approver, UUID.randomUUID(), "{\"version\":3}");
            assertThat(unverified.getResponse().getStatus()).isEqualTo(409);
            assertThat(objectMapper.readTree(unverified.getResponse().getContentAsString()).get("code").asString())
                    .isEqualTo("INSTRUCTOR_PAYMENT_TAX_NOT_VERIFIED");

            String tax = """
                    {"version":3,"taxMode":"PERSON_33","taxRuleVersion":"fixture-v27","evidenceRef":"synthetic-review-1",
                     "withholdingBase":"120000","grossAmount":"120000","incomeTax":"2000","localTax":"1000","netExpected":"117000"}
                    """;
            String taxPath = path + "/review-result";
            mockMvc.perform(patch(taxPath).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(tax.replace("fixture-v27", "unapproved"))).andExpect(status().isUnprocessableEntity());
            mockMvc.perform(patch(taxPath).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(tax.replace("117000", "116999"))).andExpect(status().isUnprocessableEntity());
            mockMvc.perform(patch(taxPath).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(tax))
                    .andExpect(status().isNoContent());
            mockMvc.perform(get(taxPath).session(finance)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(4))
                    .andExpect(jsonPath("$.result.evidenceRef").value("synthetic-review-1"))
                    .andExpect(jsonPath("$.result.netExpected").value("117000"));
            var noAccount = postBookPayment(path + "/approve", approver, UUID.randomUUID(), "{\"version\":4}");
            assertThat(noAccount.getResponse().getStatus()).isEqualTo(409);
            assertThat(objectMapper.readTree(noAccount.getResponse().getContentAsString()).get("code").asString())
                    .isEqualTo("INSTRUCTOR_PAYMENT_ACCOUNT_REQUIRED");

            jdbcTemplate.update("""
                    INSERT INTO edu.payee_secure (id, payee_id, revision_no, account_cipher, holder_cipher)
                    VALUES (?, ?, 1, 'vault:v1:synthetic-account', 'vault:v1:synthetic-holder')
                    """, account, payee);
            mockMvc.perform(get(path + "/account-versions").session(finance)).andExpect(status().isForbidden());
            jdbcTemplate.update("""
                    INSERT INTO edu.payee_secure_access (payee_id, user_id, action, granted_by) VALUES (?, ?, 'LINK', ?)
                    """, payee, financeId, superAdminId);
            mockMvc.perform(get(path + "/account-versions").session(finance)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.versions[0].id").value(account.toString()))
                    .andExpect(jsonPath("$.versions[0].revisionNo").value(1))
                    .andExpect(jsonPath("$.versions[0].accountCipher").doesNotExist());
            String link = "{\"version\":4,\"accountVersionId\":\"" + account + "\"}";
            mockMvc.perform(patch(path + "/account-version").session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(link.replace(account.toString(), UUID.randomUUID().toString())))
                    .andExpect(status().isUnprocessableEntity());
            mockMvc.perform(patch(path + "/account-version").session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(link)).andExpect(status().isNoContent());
            mockMvc.perform(patch(path + "/account-version").session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(link)).andExpect(status().isConflict());

            jdbcTemplate.update("UPDATE edu.instructor_payment SET base_fee = 120001 WHERE id = ?", id);
            var feeChanged = postBookPayment(path + "/approve", approver, UUID.randomUUID(), "{\"version\":5}");
            assertThat(feeChanged.getResponse().getStatus()).isEqualTo(409);
            assertThat(objectMapper.readTree(feeChanged.getResponse().getContentAsString()).get("code").asString())
                    .isEqualTo("INSTRUCTOR_PAYMENT_TAX_NOT_VERIFIED");
            jdbcTemplate.update("UPDATE edu.instructor_payment SET base_fee = 120000 WHERE id = ?", id);
            jdbcTemplate.update("UPDATE edu.instructor_payment SET gross_amount = 120001, net_expected = 117001 WHERE id = ?", id);
            var changed = postBookPayment(path + "/approve", approver, UUID.randomUUID(), "{\"version\":5}");
            assertThat(changed.getResponse().getStatus()).isEqualTo(409);
            assertThat(objectMapper.readTree(changed.getResponse().getContentAsString()).get("code").asString())
                    .isEqualTo("INSTRUCTOR_PAYMENT_TAX_NOT_VERIFIED");
            jdbcTemplate.update("UPDATE edu.instructor_payment SET gross_amount = 120000, net_expected = 117000 WHERE id = ?", id);

            jdbcTemplate.update("UPDATE edu.instructor_payment SET source_net = 117000.0001 WHERE id = ?", id);
            var sourceMismatch = postBookPayment(path + "/approve", approver, UUID.randomUUID(), "{\"version\":5}");
            assertThat(sourceMismatch.getResponse().getStatus()).isEqualTo(409);
            assertThat(objectMapper.readTree(sourceMismatch.getResponse().getContentAsString()).get("code").asString())
                    .isEqualTo("INSTRUCTOR_PAYMENT_SOURCE_NET_MISMATCH");
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT status = 'REVIEWED' AND version = 5 AND approved_by IS NULL AND source_net = 117000.0001
                    FROM edu.instructor_payment WHERE id = ?
                    """, Boolean.class, id)).isTrue();

            jdbcTemplate.update("UPDATE edu.instructor_payment SET source_net = 117000.0000, actual_paid = 0 WHERE id = ?", id);
            var paidMismatch = postBookPayment(path + "/approve", approver, UUID.randomUUID(), "{\"version\":5}");
            assertThat(paidMismatch.getResponse().getStatus()).isEqualTo(409);
            assertThat(objectMapper.readTree(paidMismatch.getResponse().getContentAsString()).get("code").asString())
                    .isEqualTo("INSTRUCTOR_PAYMENT_ACTUAL_PAID_MISMATCH");
            jdbcTemplate.update("UPDATE edu.instructor_payment SET actual_paid = NULL WHERE id = ?", id);

            verifyPaymentBatch(id, requester, finance, approver, secondApprover);
            var start = new CyclicBarrier(2);
            UUID firstKey = UUID.randomUUID();
            UUID secondKey = UUID.randomUUID();
            UUID winningKey;
            try (var workers = Executors.newFixedThreadPool(2)) {
                var first = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return postBookPayment(path + "/approve", approver, firstKey, "{\"version\":5}").getResponse().getStatus();
                });
                var second = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return postBookPayment(path + "/approve", secondApprover, secondKey, "{\"version\":5}").getResponse().getStatus();
                });
                int firstStatus = first.get(15, TimeUnit.SECONDS);
                int secondStatus = second.get(15, TimeUnit.SECONDS);
                assertThat(List.of(firstStatus, secondStatus)).containsExactlyInAnyOrder(200, 409);
                winningKey = firstStatus == 200 ? firstKey : secondKey;
            }
            assertThat(postBookPayment(path + "/approve", approver, winningKey, "{\"version\":5}")
                    .getResponse().getStatus()).isEqualTo(200);
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT count(*) FROM edu.instructor_payment_transition WHERE payment_id = ?
                    """, Integer.class, id)).isEqualTo(3);
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT status = 'APPROVED' AND version = 6 AND approved_by = ? AND approved_at IS NOT NULL
                    FROM edu.instructor_payment WHERE id = ?
                    """, Boolean.class, approverId, id)).isTrue();
            mockMvc.perform(patch(path).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(edit.replace("\"version\":0", "\"version\":6"))).andExpect(status().isConflict());
            var admin = loginAs("admin.tester", "TestPass!2026#");
            verifyTransferConfirmation(id, finance, approver, org, admin);
            assertInstructorLedger(id, org, approver, admin, 2, 117000);
            // The self-approval fixture also grants READ_FINANCE through APPROVER.
            jdbcTemplate.update("DELETE FROM edu.user_role WHERE user_id = ? AND role_code = 'APPROVER'", requesterId);
            verifyTransferReversal(id, finance, approver, loginAs("workflow.requester", "TestPass!2026#"), org, admin);
            verifyTaxRemittance(id, finance, approver);
            assertInstructorLedger(id, org, approver, admin, 1, 117000);
        } finally {
            jdbcTemplate.update("DELETE FROM edu.instructor_remittance_event WHERE instructor_payment_id = ?", id);
            jdbcTemplate.update("DELETE FROM edu.tax_remittance WHERE instructor_payment_id = ?", id);
            jdbcTemplate.update("""
                    DELETE FROM edu.instructor_transfer_reversal WHERE original_id IN
                    (SELECT payment_id FROM edu.instructor_transfer_confirmation WHERE instructor_payment_id = ?)
                    """, id);
            jdbcTemplate.update("""
                    DELETE FROM edu.payment WHERE reversed_payment_id IN
                    (SELECT payment_id FROM edu.instructor_transfer_confirmation WHERE instructor_payment_id = ?)
                    """, id);
            jdbcTemplate.update("DELETE FROM edu.instructor_transfer_confirmation WHERE instructor_payment_id = ?", id);
            jdbcTemplate.update("DELETE FROM edu.payment_allocation WHERE payable_id IN (SELECT id FROM edu.payable WHERE instructor_payment_id = ?)", id);
            jdbcTemplate.update("DELETE FROM edu.payable WHERE instructor_payment_id = ?", id);
            jdbcTemplate.update("DELETE FROM edu.payment WHERE transfer_ref IN (?, ?, ?, ?)",
                    "TEST-" + id, "FIRST-" + id, "FIX-" + id, "FINAL-" + id);
            jdbcTemplate.update("DELETE FROM edu.instructor_payment_transition WHERE payment_id = ?", id);
            jdbcTemplate.update("DELETE FROM edu.instructor_payment_tax_review WHERE payment_id = ?", id);
            jdbcTemplate.update("DELETE FROM edu.instructor_payment WHERE id = ?", id);
            jdbcTemplate.update("DELETE FROM edu.course_run WHERE id = ?", run);
            jdbcTemplate.update("DELETE FROM edu.payee_secure_access WHERE payee_id = ?", payee);
            jdbcTemplate.update("DELETE FROM edu.role_permission WHERE role_code = 'FINANCE' AND resource = 'PAYEE_SECURE' AND action = 'LINK'");
            jdbcTemplate.update("DELETE FROM edu.payee_secure WHERE id = ?", account);
            jdbcTemplate.update("DELETE FROM edu.payee WHERE id = ?", payee);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    private void assertInstructorLedger(UUID id, UUID org, MockHttpSession approver, MockHttpSession admin,
                                        int activeTransfers, int paid) throws Exception {
        assertThat(jdbcTemplate.queryForObject("""
                SELECT count(*) = ? AND coalesce(sum(a.amount), 0) = ? AND coalesce(sum(p.amount), 0) = ?
                FROM edu.payable d JOIN edu.payment_allocation a ON a.payable_id = d.id
                JOIN edu.payment p ON p.id = a.payment_id
                WHERE d.instructor_payment_id = ? AND p.status = 'CONFIRMED'
                  AND NOT EXISTS (SELECT 1 FROM edu.payment r
                                  WHERE r.reversed_payment_id = p.id AND r.status = 'CONFIRMED')
                """, Boolean.class, activeTransfers, paid, paid, id)).isTrue();
        var summary = mockMvc.perform(get("/api/instructor-payments").session(approver).param("keyword", "가상 지급 승인 기관"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.totals.baseFee").value("120000"))
                .andExpect(jsonPath("$.totals.withholdingTax").value("3000"))
                .andExpect(jsonPath("$.totals.netExpected").value("117000"))
                .andExpect(jsonPath("$.missingCounts.actualPaid").value(activeTransfers == 0 ? 1 : 0));
        if (activeTransfers == 0) {
            summary.andExpect(jsonPath("$.totals.actualPaid").doesNotExist());
        } else {
            summary.andExpect(jsonPath("$.totals.actualPaid").value(Integer.toString(paid)));
        }
        mockMvc.perform(get("/api/course-runs").session(admin).param("organizationId", org.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.totals.revenue").value("300000"))
                .andExpect(jsonPath("$.totals.contractedInstructorFee").value("120000"));
        mockMvc.perform(get("/api/dashboard/education-finance").session(admin)
                        .param("year", "2026").param("season", "WINTER"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revenue").value("300000"))
                .andExpect(jsonPath("$.contractedInstructorFee").value("120000"))
                .andExpect(jsonPath("$.settlementDelayedCount").value(0));
        mockMvc.perform(get("/api/dashboard/education-finance/seasons").session(admin).param("year", "2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.seasonCode == 'WINTER')].revenue").value(contains("300000")))
                .andExpect(jsonPath("$[?(@.seasonCode == 'WINTER')].contractedInstructorFee").value(contains("120000")));
        mockMvc.perform(get("/api/dashboard/education-finance/years").session(admin).param("year", "2026"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.businessYear == 2026)].revenue").value(contains("300000")))
                .andExpect(jsonPath("$[?(@.businessYear == 2026)].contractedInstructorFee").value(contains("120000")));
    }

    private void verifyTaxExamples(UUID org, UUID payee, UUID requester, MockHttpSession finance) throws Exception {
        // Synthetic review results only. No rounding or tax eligibility policy is inferred.
        record Example(String mode, int base, int income, int local, Integer supply, int vat, int expenses, int gross, int net) {}
        for (var example : List.of(
                new Example("PERSON_33", 1000000, 30000, 3000, null, 0, 0, 1000000, 967000),
                new Example("PERSON_88", 1000000, 80000, 8000, null, 0, 0, 1000000, 912000),
                new Example("VAT_EXTRA", 0, 0, 0, 1000000, 100000, 0, 1100000, 1100000),
                new Example("VAT_INCLUDED", 0, 0, 0, 909091, 90909, 0, 1000000, 1000000),
                new Example("VAT_INCLUDED", 0, 0, 0, 909091, 90909, 15000, 1015000, 1015000),
                new Example("EXEMPT", 0, 0, 0, null, 0, 0, 1000000, 1000000),
                new Example("VAT_EXTRA", 0, 0, 0, 1000000, 100000, 15000, 1115000, 1115000),
                // Same contract, independently reviewed amounts on either side of a won boundary.
                new Example("PERSON_33", 1000333, 30009, 3000, null, 0, 333, 1000333, 967324),
                new Example("PERSON_33", 1000334, 30010, 3001, null, 0, 334, 1000334, 967323),
                new Example("PERSON_33", 1000000, 30000, 3000, null, 0, 334, 1000334, 967334))) {
            UUID id = UUID.randomUUID();
            String path = "/api/instructor-payments/" + id + "/review-result";
            jdbcTemplate.update("""
                    INSERT INTO edu.instructor_payment (id, organization_id, payee_id, business_year, season_code,
                        purpose, tax_mode, base_fee, material_fee, other_amount, reimbursed_amount, requested_by, status)
                    VALUES (?, ?, ?, 2026, 'WINTER', '가상 지급 대조', 'REVIEW', 900000, 70000, 30000, ?, ?, 'SUBMITTED')
                    """, id, org, payee, example.expenses(), requester);
            try {
                String body = """
                        {"version":0,"taxMode":"%s","taxRuleVersion":"fixture-v27","evidenceRef":"synthetic",
                         "withholdingBase":%d,"incomeTax":%d,"localTax":%d,"supplyAmount":%s,"vatAmount":%d,
                         "grossAmount":%d,"netExpected":%d}
                        """.formatted(example.mode(), example.base(), example.income(),
                                example.local(), example.supply(), example.vat(), example.gross(), example.net());
                for (int delta : List.of(-1, 1)) {
                    String offByOne = body.replace("\"netExpected\":" + example.net(),
                            "\"netExpected\":" + (example.net() + delta));
                    mockMvc.perform(patch(path).session(finance).with(csrf())
                                    .contentType(MediaType.APPLICATION_JSON).content(offByOne))
                            .andExpect(status().isUnprocessableEntity())
                            .andExpect(jsonPath("$.code").value("INSTRUCTOR_PAYMENT_TAX_TOTAL_MISMATCH"));
                }
                if (example.mode().startsWith("VAT_")) {
                    for (String field : List.of("supplyAmount", "vatAmount")) {
                        int value = field.equals("supplyAmount") ? example.supply() : example.vat();
                        String prefix = "\"" + field + "\":";
                        mockMvc.perform(patch(path).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                                        .content(body.replace(prefix + value, prefix + "null")))
                                .andExpect(status().isUnprocessableEntity())
                                .andExpect(jsonPath("$.code").value("INSTRUCTOR_PAYMENT_VAT_INCOMPLETE"));
                        for (int delta : List.of(-1, 1)) {
                            mockMvc.perform(patch(path).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                                            .content(body.replace(prefix + value, prefix + (value + delta))))
                                    .andExpect(status().isUnprocessableEntity())
                                    .andExpect(jsonPath("$.code").value("INSTRUCTOR_PAYMENT_GROSS_MISMATCH"));
                        }
                    }
                }
                if ("VAT_INCLUDED".equals(example.mode())) {
                    for (String field : List.of("withholdingBase", "incomeTax", "localTax", "supplyAmount",
                            "vatAmount", "grossAmount", "netExpected")) {
                        String fractional = body.replaceFirst("(\"" + field + "\":\\d+)", "$1.1");
                        mockMvc.perform(patch(path).session(finance).with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON).content(fractional))
                                .andExpect(status().isBadRequest());
                    }
                }
                int extra = Math.max(1, example.vat());
                String inflated = body.replace("\"grossAmount\":" + example.gross(), "\"grossAmount\":" + (example.gross() + extra))
                        .replace("\"netExpected\":" + example.net(), "\"netExpected\":" + (example.net() + extra));
                mockMvc.perform(patch(path).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(inflated))
                        .andExpect(status().isUnprocessableEntity())
                        .andExpect(jsonPath("$.code").value("INSTRUCTOR_PAYMENT_GROSS_MISMATCH"));
                if ("EXEMPT".equals(example.mode())) {
                    mockMvc.perform(patch(path).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                                    .content(body.replace("\"vatAmount\":0", "\"vatAmount\":1")))
                            .andExpect(status().isUnprocessableEntity());
                    mockMvc.perform(patch(path).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                                    .content(body.replace("\"incomeTax\":0", "\"incomeTax\":0.1")))
                            .andExpect(status().isBadRequest());
                }
                mockMvc.perform(patch(path).session(finance).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isNoContent());
                mockMvc.perform(get(path).session(finance)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.version").value(1))
                        .andExpect(jsonPath("$.result.withholdingBase").value(String.valueOf(example.base())))
                        .andExpect(jsonPath("$.result.incomeTax").value(String.valueOf(example.income())))
                        .andExpect(jsonPath("$.result.localTax").value(String.valueOf(example.local())))
                        .andExpect(jsonPath("$.result.supplyAmount").value(
                                example.supply() == null ? (Object) null : example.supply().toString()))
                        .andExpect(jsonPath("$.result.vatAmount").value(String.valueOf(example.vat())))
                        .andExpect(jsonPath("$.result.grossAmount").value(String.valueOf(example.gross())))
                        .andExpect(jsonPath("$.result.netExpected").value(String.valueOf(example.net())));
                assertThat(jdbcTemplate.queryForObject("""
                        SELECT count(*) FROM edu.instructor_payment
                        WHERE id = ? AND tax_mode = ? AND tax_rule_version = 'fixture-v27'
                          AND withholding_base = ? AND income_tax = ? AND local_tax = ?
                          AND supply_amount IS NOT DISTINCT FROM ? AND vat_amount = ?
                          AND reimbursed_amount = ? AND gross_amount = ? AND net_expected = ?
                        """, Integer.class, id, example.mode(), example.base(), example.income(), example.local(),
                        example.supply(), example.vat(), example.expenses(), example.gross(), example.net()))
                        .as("Payment ledger for %s", example).isEqualTo(1);
            } finally {
                jdbcTemplate.update("DELETE FROM edu.instructor_payment_tax_review WHERE payment_id = ?", id);
                jdbcTemplate.update("DELETE FROM edu.instructor_payment WHERE id = ?", id);
            }
        }
    }

    private void verifyPaymentBatch(UUID source, MockHttpSession requester, MockHttpSession finance,
            MockHttpSession approver, MockHttpSession otherSession) throws Exception {
        UUID first = new UUID(1, 1), last = new UUID(1, 2);
        UUID key = UUID.randomUUID(), otherKey = UUID.randomUUID();
        String path = "/api/instructor-payments/batches/approve";
        String body = """
                {"businessYear":2026,"seasonCode":"WINTER","items":[{"id":"%s","version":5},{"id":"%s","version":5}]}
                """.formatted(first, last);
        try {
            for (UUID id : java.util.List.of(first, last)) {
                jdbcTemplate.update("""
                        INSERT INTO edu.instructor_payment (id, organization_id, payee_id, business_year, season_code,
                            purpose, tax_mode, tax_rule_version, base_fee, material_fee, other_amount, reimbursed_amount,
                            withholding_base, income_tax, local_tax, supply_amount, vat_amount, gross_amount, net_expected,
                            account_version_id, requested_by, status, version)
                        SELECT ?, organization_id, payee_id, business_year, season_code, 'batch fixture', tax_mode,
                            tax_rule_version, base_fee, material_fee, other_amount, reimbursed_amount, withholding_base,
                            income_tax, local_tax, supply_amount, vat_amount, gross_amount, net_expected,
                            account_version_id, requested_by, status, version FROM edu.instructor_payment WHERE id = ?
                        """, id, source);
                jdbcTemplate.update("""
                        INSERT INTO edu.instructor_payment_tax_review(payment_id,payment_version,reviewer_id,evidence_ref,
                            tax_rule_version,tax_mode,withholding_base,income_tax,local_tax,supply_amount,vat_amount,gross_amount,net_expected)
                        SELECT ?,payment_version,reviewer_id,evidence_ref,tax_rule_version,tax_mode,withholding_base,
                            income_tax,local_tax,supply_amount,vat_amount,gross_amount,net_expected
                        FROM edu.instructor_payment_tax_review WHERE payment_id=?
                        """, id, source);
            }
            assertThat(postBookPayment(path, finance, key, body).getResponse().getStatus()).isEqualTo(403);
            assertThat(postBookPayment(path, requester, key, body).getResponse().getStatus()).isEqualTo(403);
            assertThat(postBookPayment(path, approver, key, body.replace(last.toString(), first.toString()))
                    .getResponse().getStatus()).isEqualTo(400);
            assertThat(postBookPayment(path, approver, key, body.replace("WINTER", "SUMMER"))
                    .getResponse().getStatus()).isEqualTo(409);
            jdbcTemplate.update("UPDATE edu.instructor_payment SET source_net=1 WHERE id=?", last);
            assertThat(postBookPayment(path, approver, key, body).getResponse().getStatus()).isEqualTo(409);
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM edu.instructor_payment WHERE id IN (?,?) AND batch_id IS NULL
                        AND status='REVIEWED' AND version=5
                    """, Integer.class, first, last)).isEqualTo(2);
            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM edu.payment_batch WHERE id=?", Integer.class, key)).isZero();
            jdbcTemplate.update("UPDATE edu.instructor_payment SET source_net=NULL WHERE id=?", last);
            var start = new CyclicBarrier(2);
            UUID winner;
            try (var workers = Executors.newFixedThreadPool(2)) {
                var one = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return postBookPayment(path, approver, key, body).getResponse().getStatus();
                });
                var two = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return postBookPayment(path, otherSession, otherKey, body).getResponse().getStatus();
                });
                int status = one.get(15, TimeUnit.SECONDS);
                assertThat(java.util.List.of(status, two.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
                winner = status == 200 ? key : otherKey;
            }
            var replay = postBookPayment(path, approver, winner, body).getResponse();
            assertThat(replay.getStatus()).isEqualTo(200);
            var result = objectMapper.readTree(replay.getContentAsString());
            assertThat(result.get("count").asInt()).isEqualTo(2);
            int number = result.get("batchNo").asInt();
            assertThat(number).isPositive();
            assertThat(postBookPayment(path, approver, winner, body.replace("WINTER", "SUMMER"))
                    .getResponse().getStatus()).isEqualTo(409);
            mockMvc.perform(get("/api/instructor-payments").session(approver).param("year","2026")
                    .param("season","WINTER").param("batchNo",String.valueOf(number)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(2))
                    .andExpect(jsonPath("$.rows[0].batchNo").value(number))
                    .andExpect(jsonPath("$.rows[1].status").value("APPROVED"));
        } finally {
            jdbcTemplate.update("DELETE FROM edu.instructor_payment_transition WHERE payment_id IN (?,?)", first, last);
            jdbcTemplate.update("DELETE FROM edu.instructor_payment_tax_review WHERE payment_id IN (?,?)", first, last);
            jdbcTemplate.update("DELETE FROM edu.instructor_payment WHERE id IN (?,?)", first, last);
            jdbcTemplate.update("DELETE FROM edu.payment_batch WHERE id IN (?,?)", key, otherKey);
        }
    }

    private void verifyTransferConfirmation(UUID id, MockHttpSession finance, MockHttpSession approver,
                                            UUID org, MockHttpSession admin) throws Exception {
        String path = "/api/instructor-payments/" + id + "/confirm-transfer";
        String date = jdbcTemplate.queryForObject("SELECT (now() AT TIME ZONE 'Asia/Seoul')::date::text", String.class);
        String ref = "TEST-" + id;
        String body = """
                {"version":6,"amount":"117000","paidDate":"%s","transferRef":"%s","evidenceChecked":true}
                """.formatted(date, ref);
        assertThat(postBookPayment(path, approver, UUID.randomUUID(), body).getResponse().getStatus()).isEqualTo(403);
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), body.replace("117000", "116999"))
                .getResponse().getStatus()).isEqualTo(409);
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), body.replace(date, "2099-01-01"))
                .getResponse().getStatus()).isEqualTo(409);
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), body.replace("true", "false"))
                .getResponse().getStatus()).isEqualTo(400);
        var secondFinance = loginAs("workflow.finance", "TestPass!2026#");
        jdbcTemplate.update("INSERT INTO edu.payment (amount, paid_at, transfer_ref) VALUES (117000, now(), ?)", ref);
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), body).getResponse().getStatus()).isEqualTo(409);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT status = 'APPROVED' AND version = 6 AND actual_paid IS NULL AND paid_at IS NULL
                FROM edu.instructor_payment WHERE id = ?
                """, Boolean.class, id)).isTrue();
        jdbcTemplate.update("DELETE FROM edu.payment WHERE transfer_ref = ?", ref);
        String partial = body.replace("117000", "50000").replace(ref, "FIRST-" + id)
                .replace("\"evidenceChecked\"", "\"partial\":true,\"evidenceChecked\"");
        UUID partialKey = UUID.randomUUID();
        assertThat(postBookPayment(path, finance, partialKey, partial).getResponse().getContentAsString())
                .contains("\"status\":\"PARTIAL\"");
        assertThat(jdbcTemplate.queryForObject("""
                SELECT status = 'PARTIAL' AND version = 7 AND actual_paid = 50000 AND paid_at IS NULL
                FROM edu.instructor_payment WHERE id = ?
                """, Boolean.class, id)).isTrue();
        assertInstructorLedger(id, org, approver, admin, 1, 50000);
        String balance = body.replace("\"version\":6", "\"version\":7").replace("117000", "67000");
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), balance.replace("67000", "67001")
                .replace("\"evidenceChecked\"", "\"partial\":true,\"evidenceChecked\""))
                .getResponse().getStatus()).isEqualTo(409);
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), balance.replace("67000", "66999"))
                .getResponse().getStatus()).isEqualTo(409);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                return postBookPayment(path, finance, first, balance).getResponse().getStatus();
            });
            var b = pool.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                return postBookPayment(path, secondFinance, second, balance).getResponse().getStatus();
            });
            int statusA = a.get(15, TimeUnit.SECONDS);
            assertThat(List.of(statusA, b.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
            UUID key = statusA == 200 ? first : second;
            assertThat(postBookPayment(path, finance, partialKey, partial).getResponse().getContentAsString())
                    .contains("\"status\":\"PARTIAL\"");
            assertThat(postBookPayment(path, finance, key, balance).getResponse().getStatus()).isEqualTo(200);
            assertThat(postBookPayment(path, finance, key, balance.replace(ref, ref + "-X"))
                    .getResponse().getStatus()).isEqualTo(409);
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT count(*) FROM edu.instructor_payment ip
                    JOIN edu.payable d ON d.instructor_payment_id = ip.id
                    JOIN edu.payment_allocation a ON a.payable_id = d.id
                    JOIN edu.payment p ON p.id = a.payment_id
                    WHERE ip.id = ? AND ip.status = 'PAID' AND ip.version = 8 AND ip.actual_paid = 117000
                      AND d.amount = ip.net_expected AND p.amount = a.amount AND a.amount = 67000
                      AND ip.actual_paid = (SELECT sum(amount) FROM edu.payment_allocation WHERE payable_id = d.id)
                      AND ip.paid_at = p.paid_at AND (p.paid_at AT TIME ZONE 'Asia/Seoul')::date::text = ?
                      AND p.transfer_ref = ?
                    """, Integer.class, id, date, ref)).isEqualTo(1);
        }
    }

    private void verifyTransferReversal(UUID id, MockHttpSession finance, MockHttpSession approver,
            MockHttpSession requester, UUID org, MockHttpSession admin) throws Exception {
        String path = "/api/instructor-payments/" + id;
        String reverse = path + "/reverse-transfer";
        String date = jdbcTemplate.queryForObject("SELECT (now() AT TIME ZONE 'Asia/Seoul')::date::text", String.class);
        UUID first = jdbcTemplate.queryForObject("SELECT id FROM edu.payment WHERE transfer_ref = ?", UUID.class, "FIRST-" + id);
        UUID last = jdbcTemplate.queryForObject("SELECT id FROM edu.payment WHERE transfer_ref = ?", UUID.class, "TEST-" + id);
        mockMvc.perform(get(path + "/transfers").session(requester)).andExpect(status().isForbidden());
        mockMvc.perform(get(path + "/transfers").session(approver)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].amount").value("67000"));
        String cancel = """
                {"version":8,"paymentId":"%s","reason":"DUPLICATE","evidenceChecked":true}
                """.formatted(first);
        assertThat(postBookPayment(reverse, approver, UUID.randomUUID(), cancel).getResponse().getStatus()).isEqualTo(403);
        assertThat(postBookPayment(reverse, finance, UUID.randomUUID(), cancel.replace("true", "false"))
                .getResponse().getStatus()).isEqualTo(400);
        UUID key = UUID.randomUUID();
        String fix = """
                {"version":8,"paymentId":"%s","reason":"ENTRY_ERROR","evidenceChecked":true,
                 "replacement":{"amount":"50000","paidDate":"%s","transferRef":"FIX-%s"}}
                """.formatted(first, date, id);
        assertThat(postBookPayment(reverse, finance, key, fix.replace("FIX-", "TEST-")).getResponse().getStatus()).isEqualTo(409);
        var secondFinance = loginAs("workflow.finance", "TestPass!2026#");
        UUID applied = racePayments(reverse, finance, secondFinance, fix, fix, key, UUID.randomUUID(), 200);
        assertThat(postBookPayment(reverse, finance, applied, fix).getResponse().getStatus()).isEqualTo(200);
        assertThat(postBookPayment(reverse, finance, applied, cancel).getResponse().getStatus()).isEqualTo(409);
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.instructor_transfer_reversal WHERE original_id = ?",
                Integer.class, first)).isEqualTo(1);
        assertThat(postBookPayment(reverse, finance, UUID.randomUUID(), cancel.replace("\"version\":8", "\"version\":10"))
                .getResponse().getStatus()).isEqualTo(409);
        mockMvc.perform(get(path + "/transfers").session(finance)).andExpect(status().isOk())
                .andExpect(jsonPath("$[2].replacementRef").value("FIX-" + id));
        assertInstructorLedger(id, org, approver, admin, 2, 117000);
        String removeLast = cancel.replace(first.toString(), last.toString()).replace("\"version\":8", "\"version\":10");
        racePayments(reverse, finance, secondFinance, removeLast, removeLast, UUID.randomUUID(), UUID.randomUUID(), 200);
        assertThat(jdbcTemplate.queryForObject("""
                SELECT actual_paid = 50000 AND status = 'PARTIAL' AND paid_at IS NULL AND version = 11
                FROM edu.instructor_payment WHERE id = ?
                """, Boolean.class, id)).isTrue();
        assertInstructorLedger(id, org, approver, admin, 1, 50000);
        UUID fixed = jdbcTemplate.queryForObject("SELECT id FROM edu.payment WHERE transfer_ref = ?", UUID.class, "FIX-" + id);
        assertThat(postBookPayment(reverse, finance, UUID.randomUUID(),
                removeLast.replace(last.toString(), fixed.toString()).replace("\"version\":10", "\"version\":11"))
                .getResponse().getContentAsString()).contains("\"status\":\"APPROVED\"");
        assertInstructorLedger(id, org, approver, admin, 0, 0);
        String settle = """
                {"version":12,"amount":"117000","paidDate":"%s","transferRef":"FINAL-%s","evidenceChecked":true}
                """.formatted(date, id);
        assertThat(postBookPayment(path + "/confirm-transfer", finance, UUID.randomUUID(), settle)
                .getResponse().getStatus()).isEqualTo(200);
    }

    private void verifyTaxRemittance(UUID id, MockHttpSession finance, MockHttpSession approver) throws Exception {
        String path = "/api/instructor-payments/" + id + "/tax-remittance";
        String date = jdbcTemplate.queryForObject("SELECT (now() AT TIME ZONE 'Asia/Seoul')::date::text", String.class);
        String filing = """
                {"version":13,"step":"FILE","taxMonth":"%s","date":"%s","evidenceChecked":true}
                """.formatted(date.substring(0, 7), date);
        String payment = filing.replace("FILE", "PAY");
        mockMvc.perform(get(path).session(finance)).andExpect(status().isOk())
                .andExpect(jsonPath("$.incomeTax").value("2000")).andExpect(jsonPath("$.localTax").value("1000"))
                .andExpect(jsonPath("$.status").value("PENDING"));
        assertThat(postBookPayment(path, approver, UUID.randomUUID(), filing).getResponse().getStatus()).isEqualTo(403);
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), payment).getResponse().getStatus()).isEqualTo(409);
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), filing.replace("true", "false"))
                .getResponse().getStatus()).isEqualTo(400);
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), filing.replace(date, "2099-01-01"))
                .getResponse().getStatus()).isEqualTo(409);
        UUID key = UUID.randomUUID();
        assertThat(postBookPayment(path, finance, key, filing).getResponse().getStatus()).isEqualTo(200);
        assertThat(postBookPayment(path, finance, key, filing).getResponse().getStatus()).isEqualTo(200);
        assertThat(postBookPayment(path, finance, key, payment).getResponse().getStatus()).isEqualTo(409);
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), filing).getResponse().getStatus()).isEqualTo(409);
        assertThat(postBookPayment(path, finance, UUID.randomUUID(), payment).getResponse().getStatus()).isEqualTo(200);
        mockMvc.perform(get(path).session(approver)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID")).andExpect(jsonPath("$.paidDate").value(date))
                .andExpect(jsonPath("$.filedDate").value(date));
        jdbcTemplate.update("UPDATE edu.instructor_payment SET version = version + 1 WHERE id = ?", id);
        mockMvc.perform(get(path).session(finance)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVIEW_REQUIRED"));
    }

    private void verifyPaymentCategorySort(MockHttpSession requester, String field, String first, String last)
            throws Exception {
        for (String direction : List.of("asc", "desc")) {
            mockMvc.perform(get("/api/instructor-payments").session(requester).param("keyword", "대조")
                            .param("sort", field + "," + direction).param("size", "1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(4))
                    .andExpect(jsonPath("$.rows[0]." + field).value(direction.equals("asc") ? first : last))
                    .andExpect(jsonPath("$.totals").isEmpty());
        }
    }

    private void verifyMissingPaymentAmounts(UUID org, UUID payee, MockHttpSession financial,
                                             MockHttpSession requester) throws Exception {
        String api = "/api/instructor-payments";
        jdbcTemplate.update("""
                INSERT INTO edu.instructor_payment (organization_id, payee_id, business_year, season_code, purpose,
                    tax_mode, status, base_fee, material_fee, other_amount, reimbursed_amount, withholding_base,
                    vat_amount, income_tax, local_tax, net_expected, source_net, actual_paid)
                VALUES (?, ?, 2026, 'WINTER', '누락검증 영원', 'REVIEW', 'DRAFT', 0, 0, 0, 0, 0, 0, 0, 0, 10, 0, 0),
                       (?, ?, 2026, 'WINTER', '누락검증 미정', 'REVIEW', 'DRAFT', NULL, NULL, NULL, NULL, NULL,
                        NULL, 0, NULL, NULL, NULL, NULL),
                       (?, ?, 2026, 'WINTER', '누락검증 취소', 'REVIEW', 'REVERSED', NULL, NULL, NULL, NULL,
                        NULL, NULL, NULL, NULL, NULL, NULL, NULL)
                """, org, payee, org, payee, org, payee);
        for (String field : List.of("baseFee", "materialFee", "otherAmount", "reimbursedAmount", "withholdingBase",
                "vatAmount", "withholdingTax", "netExpected", "sourceNet", "actualPaid")) {
            mockMvc.perform(get(api).session(financial).param("organizationId", org.toString())
                            .param("keyword", "누락검증").param("missingAmount", field))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].purpose").value("누락검증 미정"))
                    .andExpect(jsonPath("$.missingCounts." + field).value(1))
                    .andExpect(jsonPath("$.totals." + field).doesNotExist());
        }
        var missingCsv = mockMvc.perform(get(api + "/export").session(financial).param("organizationId", org.toString())
                        .param("keyword", "누락검증").param("missingAmount", "actualPaid")
                        .param("columns", "actualPaid", "purpose"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString().lines().toList();
        assertThat(missingCsv).hasSize(5);
        assertThat(missingCsv.get(1)).isEqualTo("\"\",\"누락검증 미정\"");
        assertThat(missingCsv.get(3)).isEqualTo("\"미확인\",\"\"");
        assertThat(missingCsv.getLast()).isEqualTo("\"미확인 1건\",\"\"");
        mockMvc.perform(get(api).session(financial).param("keyword", "대조").param("mismatchOnly", "true")
                        .param("missingAmount", "actualPaid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.totals.sourceNet").value("10.0001"));
        mockMvc.perform(get(api).session(requester).param("missingAmount", "sourceNet"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(api).session(financial).param("missingAmount", "paidDate"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void instructorPaymentDraftsUseScopedAssignmentsAndLeaveTaxUncalculated() throws Exception {
        UUID org = UUID.randomUUID();
        UUID otherOrg = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        UUID otherRun = UUID.randomUUID();
        UUID instructor = UUID.randomUUID();
        UUID otherInstructor = UUID.randomUUID();
        UUID payee = UUID.randomUUID();
        UUID otherPayee = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1),
                       (2026, 'SUMMER', DATE '2026-06-01', DATE '2026-08-31', 3) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?), (?, ?)",
                org, "가상 지급 기관", otherOrg, "가상 지급 기관 외부");
        jdbcTemplate.update("""
                INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code, start_date, end_date)
                VALUES (?, ?, '가상 지급 교육', 2026, 'WINTER', DATE '2026-01-10', DATE '2026-01-15'),
                    (?, ?, '외부 가상 교육', 2026, 'WINTER', NULL, NULL)
                """, run, org, otherRun, otherOrg);
        jdbcTemplate.update("INSERT INTO edu.instructor (id, name) VALUES (?, '가상 강사'), (?, '외부 가상 강사')",
                instructor, otherInstructor);
        jdbcTemplate.update("""
                INSERT INTO edu.assignment (run_id, instructor_id, fee_unit) VALUES (?, ?, 'TOTAL'), (?, ?, 'TOTAL')
                """, run, instructor, otherRun, otherInstructor);
        jdbcTemplate.update("""
                INSERT INTO edu.payee (id, instructor_id, type, legal_name) VALUES
                    (?, NULL, 'PERSON', '가상 지급대상'), (?, ?, 'PERSON', '외부 가상 지급대상')
                """, payee, otherPayee, otherInstructor);
        jdbcTemplate.update("""
                INSERT INTO edu.instructor_payment (organization_id, payee_id, business_year, season_code, purpose,
                    tax_mode, original_period, base_fee, source_net, reimbursed_amount, other_amount,
                    withholding_base, income_tax, local_tax, vat_amount, net_expected, actual_paid, status, payment_kind, note)
                VALUES (?, ?, 2026, 'WINTER', '가상 이관 이력', 'REVIEW', '가상 원본 기간', 5, 4.2500, 0, 7,
                    12, 2, 1, 0, 9, 8, 'REVIEW_REQUIRED', '가상 특강료', '증빙 Ref_10% 확인'),
                    (?, ?, 2026, 'WINTER', '외부 이력', 'REVIEW', NULL, 20, NULL, NULL, NULL,
                    NULL, NULL, NULL, NULL, NULL, NULL, 'DRAFT', '가상 특강료', '증빙 Ref_10% 확인')
                """, org, payee, otherOrg, otherPayee);
        UUID staff = createSeedUser("payment.staff", "가상 초안 요청자", "TestPass!2026#", false, "STAFF");
        UUID finance = createSeedUser("payment.finance", "가상 지급 재무", "TestPass!2026#", false, "FINANCE");
        jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?), (?, ?)",
                staff, org, finance, org);

        try {
            String api = "/api/instructor-payments";
            var requester = loginAs("payment.staff", "TestPass!2026#");
            var financial = loginAs("payment.finance", "TestPass!2026#");
            var admin = loginAs("admin.tester", "TestPass!2026#");
            String links = "/api/instructors/" + instructor + "/payees";
            String linkRequest = "{\"version\":0,\"linked\":true}";
            mockMvc.perform(get(links).session(requester).param("keyword", "가상 지급대상"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(patch(links + "/" + payee).session(requester).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(linkRequest))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(links).session(admin).param("keyword", "가상 지급대상"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.candidates.length()").value(1))
                    .andExpect(jsonPath("$.candidates[0].id").value(payee.toString()))
                    .andExpect(jsonPath("$.candidates[0].businessNo").doesNotExist());
            mockMvc.perform(get(api + "/options/payees").session(requester).param("runId", run.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
            mockMvc.perform(patch(links + "/" + otherPayee).session(admin).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(linkRequest))
                    .andExpect(status().isConflict());
            mockMvc.perform(patch(links + "/" + payee).session(admin).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(linkRequest))
                    .andExpect(status().isNoContent());
            mockMvc.perform(get(links).session(admin).param("keyword", payee.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.candidates").isEmpty())
                    .andExpect(jsonPath("$.linked[0].id").value(payee.toString()))
                    .andExpect(jsonPath("$.version").value(1));
            mockMvc.perform(get(api + "/options/runs").session(requester)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(run.toString()));
            mockMvc.perform(get(api + "/options/payees").session(requester).param("runId", otherRun.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mockMvc.perform(get(api + "/options/payees").session(requester).param("runId", run.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(payee.toString()));

            String draft = "{\"runId\":\"%s\",\"payeeId\":\"%s\",\"purpose\":\"가상 강의료\"}".formatted(run, payee);
            String amounts = draft.substring(0, draft.length() - 1)
                    + ",\"amounts\":{\"baseFee\":\"999999999999999999\",\"reimbursedAmount\":\"0\"}}";
            assertThat(postBookPayment(api, requester, UUID.randomUUID(), amounts).getResponse().getStatus()).isEqualTo(403);
            assertThat(postBookPayment(api, requester, UUID.randomUUID(), draft.replace(payee.toString(), otherPayee.toString()))
                    .getResponse().getStatus()).isEqualTo(422);
            assertThat(postBookPayment(api, requester, UUID.randomUUID(), draft.replace(run.toString(), otherRun.toString())
                    .replace(payee.toString(), otherPayee.toString())).getResponse().getStatus()).isEqualTo(422);
            UUID requestKey = UUID.randomUUID();
            var created = postBookPayment(api, requester, requestKey, draft);
            assertThat(created.getResponse().getStatus()).isEqualTo(201);
            assertThat(postBookPayment(api, requester, requestKey, draft).getResponse().getContentAsString())
                    .isEqualTo(created.getResponse().getContentAsString());
            UUID draftId = UUID.fromString(objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asString());
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT tax_mode = 'REVIEW' AND status = 'DRAFT' AND material_fee IS NULL AND net_expected IS NULL
                        AND account_version_id IS NULL AND actual_paid IS NULL FROM edu.instructor_payment WHERE id = ?
                    """, Boolean.class, draftId)).isTrue();
            assertThat(postBookPayment(api, financial, UUID.randomUUID(), amounts).getResponse().getStatus()).isEqualTo(201);

            mockMvc.perform(get(api).session(requester).param("year", "2026").param("season", "WINTER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(3))
                    .andExpect(jsonPath("$.rows[0].baseFee").doesNotExist())
                    .andExpect(jsonPath("$.totals").isEmpty()).andExpect(jsonPath("$.missingCounts").isEmpty());
            mockMvc.perform(get(api).session(financial).param("year", "2026").param("season", "WINTER").param("size", "1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.totals.baseFee").value("1000000000000000004"))
                    .andExpect(jsonPath("$.totals.reimbursedAmount").value("0"))
                    .andExpect(jsonPath("$.totals.otherAmount").value("7"))
                    .andExpect(jsonPath("$.totals.withholdingBase").value("12"))
                    .andExpect(jsonPath("$.totals.withholdingTax").value("3"))
                    .andExpect(jsonPath("$.totals.vatAmount").value("0"))
                    .andExpect(jsonPath("$.totals.netExpected").value("9"))
                    .andExpect(jsonPath("$.totals.sourceNet").value("4.2500"))
                    .andExpect(jsonPath("$.totals.actualPaid").value("8"))
                    .andExpect(jsonPath("$.missingCounts.sourceNet").value(2))
                    .andExpect(jsonPath("$.missingCounts.withholdingTax").value(2))
                    .andExpect(jsonPath("$.missingCounts.reimbursedAmount").value(1));
            mockMvc.perform(get(api).session(financial).param("size", "1").param("sort", "baseFee,asc"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].baseFee").value("5"))
                    .andExpect(jsonPath("$.totals.baseFee").value("1000000000000000004"));
            mockMvc.perform(get(api).session(financial).param("size", "1").param("page", "2").param("sort", "baseFee,asc"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].baseFee").value("999999999999999999"));
            mockMvc.perform(get(api).session(financial).param("size", "1").param("sort", "baseFee,desc"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].baseFee").value("999999999999999999"));
            mockMvc.perform(get(api).session(requester).param("sort", "actualPaid,desc"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(api).session(requester).param("sort", "purpose,desc"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].purpose").value("가상 이관 이력"));
            mockMvc.perform(get(api).session(requester).param("keyword", "특강"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].paymentKind").value("가상 특강료"))
                    .andExpect(jsonPath("$.rows[0].baseFee").doesNotExist())
                    .andExpect(jsonPath("$.totals").isEmpty());
            mockMvc.perform(get(api).session(financial).param("keyword", " ref_10% "))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].note").value("증빙 Ref_10% 확인"))
                    .andExpect(jsonPath("$.totals.baseFee").value("5"))
                    .andExpect(jsonPath("$.missingCounts.sourceNet").value(0));
            mockMvc.perform(get(api).session(financial).param("keyword", "Ref%확인"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get(api).session(financial).param("organizationId", org.toString())
                            .param("keyword", "증빙").param("status", "DRAFT"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get(api).session(financial).param("sort", "unknown,asc"))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(get(api).session(financial).param("organizationId", org.toString())
                            .param("status", "DRAFT").param("size", "1").param("sort", "baseFee,asc"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(2))
                    .andExpect(jsonPath("$.rows[0].status").value("DRAFT"))
                    .andExpect(jsonPath("$.totals.baseFee").value("999999999999999999"))
                    .andExpect(jsonPath("$.missingCounts.sourceNet").value(2))
                    .andExpect(jsonPath("$.totals.sourceNet").doesNotExist());
            mockMvc.perform(get(api).session(requester).param("status", "REVIEW_REQUIRED"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].purpose").value("가상 이관 이력"))
                    .andExpect(jsonPath("$.totals").isEmpty()).andExpect(jsonPath("$.missingCounts").isEmpty());
            mockMvc.perform(get(api).session(financial).param("keyword", "이관 이력").param("status", "DRAFT"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0))
                    .andExpect(jsonPath("$.rows").isEmpty()).andExpect(jsonPath("$.totals").isEmpty());
            mockMvc.perform(get(api).session(financial).param("status", "UNKNOWN"))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(get(api).session(financial).param("keyword", "이관 이력"))
                    .andExpect(jsonPath("$.totals.sourceNet").value("4.2500"))
                    .andExpect(jsonPath("$.missingCounts.sourceNet").value(0))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].originalPeriod").value("가상 원본 기간"))
                    .andExpect(jsonPath("$.rows[0].sourceNet").value("4.2500"));
            mockMvc.perform(get(api).session(financial).param("organizationId", org.toString()).param("size", "1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(3))
                    .andExpect(jsonPath("$.totals.baseFee").value("1000000000000000004"));
            mockMvc.perform(get(api).session(requester).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(3))
                    .andExpect(jsonPath("$.totals.baseFee").doesNotExist());
            mockMvc.perform(get(api).session(financial).param("organizationId", otherOrg.toString()))
                    .andExpect(jsonPath("$.totals").isEmpty()).andExpect(jsonPath("$.missingCounts.actualPaid").value(0))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get(api).session(loginAs("auditor.tester", "TestPass!2026#"))
                            .param("organizationId", org.toString()))
                    .andExpect(status().isForbidden());
            mockMvc.perform(patch(links + "/" + payee).session(admin).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"linked\":false}"))
                    .andExpect(status().isConflict());
            mockMvc.perform(patch(links + "/" + payee).session(admin).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"linked\":false}"))
                    .andExpect(status().isNoContent());
            mockMvc.perform(get(api + "/options/payees").session(requester).param("runId", run.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
            assertThat(jdbcTemplate.queryForObject("SELECT payee_id FROM edu.instructor_payment WHERE id = ?",
                    UUID.class, draftId)).isEqualTo(payee);
            jdbcTemplate.update("""
                    INSERT INTO edu.instructor_payment (organization_id, payee_id, business_year, season_code,
                        purpose, tax_mode, status, net_expected, source_net, actual_paid, paid_at, approved_by)
                    VALUES (?, ?, 2026, 'WINTER', '대조 원본', 'VAT_INCLUDED', 'REVIEW_REQUIRED', 10, 10.0001, NULL, NULL, NULL),
                           (?, ?, 2026, 'SUMMER', '대조 지급', 'REVIEW', 'PAID', 20, NULL, 0, now(), ?),
                           (?, ?, 2026, 'WINTER', '대조 부분', 'VAT_INCLUDED', 'PARTIAL', 30, 30.0000, 5, NULL, NULL),
                           (?, ?, 2026, 'WINTER', '대조 미정', 'REVIEW', 'DRAFT', NULL, 40, NULL, NULL, NULL)
                    """, org, payee, org, payee, superAdminId, org, payee, org, payee);
            verifyPaymentCategorySort(requester, "seasonCode", "WINTER", "SUMMER");
            verifyPaymentCategorySort(requester, "status", "DRAFT", "REVIEW_REQUIRED");
            verifyPaymentCategorySort(requester, "taxMode", "VAT_INCLUDED", "REVIEW");
            mockMvc.perform(get(api).session(financial).param("keyword", "대조").param("taxMode", "VAT_INCLUDED")
                            .param("organizationId", org.toString()).param("size", "1").param("sort", "netExpected,asc"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(2))
                    .andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.rows[0].taxMode").value("VAT_INCLUDED"))
                    .andExpect(jsonPath("$.totals.netExpected").value("40"))
                    .andExpect(jsonPath("$.totals.sourceNet").value("40.0001"))
                    .andExpect(jsonPath("$.totals.actualPaid").value("5"))
                    .andExpect(jsonPath("$.missingCounts.actualPaid").value(1));
            mockMvc.perform(get(api).session(requester).param("keyword", "대조").param("taxMode", "REVIEW"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(2))
                    .andExpect(jsonPath("$.totals").isEmpty());
            mockMvc.perform(get(api).session(financial).param("keyword", "대조").param("taxMode", "REVIEW")
                            .param("status", "REVIEW_REQUIRED"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get(api).session(financial).param("taxMode", "REVIEW_REQUIRED"))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(get(api).session(financial).param("keyword", "대조").param("taxMode", "REVIEW")
                            .param("mismatchOnly", "true").param("missingAmount", "actualPaid"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get(api).session(financial).param("mismatchOnly", "true").param("keyword", "대조")
                            .param("organizationId", org.toString()).param("size", "1").param("sort", "netExpected,asc"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(2))
                    .andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.rows[0].purpose").value("대조 원본"))
                    .andExpect(jsonPath("$.totals.netExpected").value("30"))
                    .andExpect(jsonPath("$.totals.sourceNet").value("10.0001"))
                    .andExpect(jsonPath("$.totals.actualPaid").value("0"))
                    .andExpect(jsonPath("$.missingCounts.actualPaid").value(1));
            mockMvc.perform(get(api).session(financial).param("mismatchOnly", "true").param("status", "PAID"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].purpose").value("대조 지급"));
            mockMvc.perform(get(api).session(requester).param("mismatchOnly", "true"))
                    .andExpect(status().isForbidden());
            verifyMissingPaymentAmounts(org, payee, financial, requester);
        } finally {
            jdbcTemplate.update("DELETE FROM edu.instructor_payment WHERE organization_id IN (?, ?)", org, otherOrg);
            jdbcTemplate.update("DELETE FROM edu.assignment WHERE run_id IN (?, ?)", run, otherRun);
            jdbcTemplate.update("DELETE FROM edu.course_run WHERE id IN (?, ?)", run, otherRun);
            jdbcTemplate.update("DELETE FROM edu.payee WHERE id IN (?, ?)", payee, otherPayee);
            jdbcTemplate.update("DELETE FROM edu.instructor WHERE id IN (?, ?)", instructor, otherInstructor);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id IN (?, ?)", org, otherOrg);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id IN (?, ?)", org, otherOrg);
        }
    }

    @Test
    void directoryEnforcesOrganizationBoundariesAndActiveDepartments() throws Exception {
        UUID org = UUID.randomUUID(), other = UUID.randomUUID(), department = UUID.randomUUID(), contact = UUID.randomUUID();
        String path = "/api/organizations/" + org + "/directory";
        String second = "/api/organizations/" + other + "/directory";
        String dep = path + "/departments/" + department, person = path + "/contacts/" + contact;
        var admin = loginAs("admin.tester", "TestPass!2026#");
        String team = "{\"name\":\"가상부서\",\"active\":true}";
        String stop = "{\"name\":\"가상부서\",\"active\":false,\"version\":0}";
        String body = """
                {"name":"가상담당자","departmentId":"%s","email":"synthetic@example.invalid","active":true}
                """.formatted(department);
        jdbcTemplate.update("INSERT INTO edu.organization(id,name) VALUES (?,?),(?,?)", org, "Org " + org, other, "Org " + other);
        try {
            jdbcTemplate.update("INSERT INTO edu.employee_scope(user_id,organization_id) VALUES (?,?)", viewerId, org);
            mockMvc.perform(get(path).session(loginAs("viewer.tester", "TestPass!2026#"))).andExpect(status().isForbidden());
            jdbcTemplate.update("INSERT INTO edu.role_permission VALUES ('VIEWER','ORGANIZATION','READ_CONTACT')");
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            mockMvc.perform(get(second).session(viewer)).andExpect(status().isNotFound());
            mockMvc.perform(put(dep).session(viewer).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(team))
                    .andExpect(status().isForbidden());
            for (int i = 0; i < 2; i++) {
                mockMvc.perform(put(dep).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(team))
                        .andExpect(status().isNoContent());
                mockMvc.perform(put(person).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isNoContent());
            }
            mockMvc.perform(put(second + "/contacts/" + UUID.randomUUID()).session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("INVALID_DEPARTMENT"));
            mockMvc.perform(put(path + "/departments/" + UUID.randomUUID()).session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(team)).andExpect(status().isConflict());
            mockMvc.perform(get(path).session(viewer)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("no-store")))
                    .andExpect(jsonPath("$.contacts.length()").value(1))
                    .andExpect(jsonPath("$.contacts[0].departmentId").value(department.toString()));
            mockMvc.perform(put(dep).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(stop))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DEPARTMENT_IN_USE"));
            String move = "{\"name\":\"가상담당자\",\"active\":true,\"version\":0}";
            mockMvc.perform(put(person).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(move))
                    .andExpect(status().isNoContent());
            mockMvc.perform(put(person).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(move))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DIRECTORY_STALE"));
            mockMvc.perform(put(dep).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(stop))
                    .andExpect(status().isNoContent());
            mockMvc.perform(put(path + "/contacts/" + UUID.randomUUID()).session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
            jdbcTemplate.update("UPDATE edu.organization SET active=false WHERE id=?", org);
            mockMvc.perform(put(person).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(move))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ORGANIZATION_INACTIVE"));
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT COUNT(*) FROM edu.audit_event WHERE target_id=? AND safe_details::text LIKE '%synthetic@example.invalid%'
                    """, Integer.class, contact.toString())).isZero();
        } finally {
            jdbcTemplate.update("DELETE FROM edu.role_permission WHERE role_code='VIEWER' AND resource='ORGANIZATION' AND action='READ_CONTACT'");
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id=?", org);
            jdbcTemplate.update("DELETE FROM edu.organization_contact WHERE organization_id IN (?,?)", org, other);
            jdbcTemplate.update("DELETE FROM edu.organization_department WHERE organization_id IN (?,?)", org, other);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id IN (?,?)", org, other);
        }
    }

    @Test
    void bookCatalogProtectsPermissionsVersionsAndHistoricalOrders() throws Exception {
        var admin = loginAs("admin.tester", "TestPass!2026#");
        var viewer = loginAs("viewer.tester", "TestPass!2026#");
        UUID org = UUID.randomUUID(), book = UUID.randomUUID(), supplier = UUID.randomUUID();
        String books = "/api/book-catalog/BOOK", suppliers = "/api/book-catalog/SUPPLIER";
        String bookPath = books + "/" + book, supplierPath = suppliers + "/" + supplier;
        String title = "Synthetic " + book, vendor = "Supplier " + supplier;
        String bookBody = """
                {"name":"%s","edition":"2판","isbn":"978-0-306-40615-7","listPrice":"12000","active":true}
                """.formatted(title);
        String supplierBody = """
                {"name":"%s","contact":"test@example.invalid","active":true}
                """.formatted(vendor);
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("INSERT INTO edu.organization(id,name) VALUES (?,?)", org, "Catalog " + org);
        try {
            mockMvc.perform(get(suppliers).session(viewer)).andExpect(status().isForbidden());
            mockMvc.perform(put(bookPath).session(viewer).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(bookBody)).andExpect(status().isForbidden());
            mockMvc.perform(put(bookPath).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(bookBody.replace("40615-7","40615-8"))).andExpect(status().isBadRequest());
            for (int i = 0; i < 2; i++) {
                mockMvc.perform(put(bookPath).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(bookBody)).andExpect(status().isNoContent());
                mockMvc.perform(put(supplierPath).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(supplierBody)).andExpect(status().isNoContent());
            }
            mockMvc.perform(put(books + "/" + UUID.randomUUID()).session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(bookBody)).andExpect(status().isConflict());
            mockMvc.perform(put(suppliers + "/" + UUID.randomUUID()).session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(supplierBody)).andExpect(status().isConflict());
            mockMvc.perform(get(books).session(admin).param("keyword","978-0-306").param("active","true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].isbn").value("9780306406157"))
                    .andExpect(jsonPath("$.rows[0].listPrice").value("12000"));
            String order = """
                    {"organizationId":"%s","businessYear":2026,"orderDate":"2026-01-01","supplierId":"%s",
                     "items":[{"bookId":"%s","quantity":2,"unitPrice":10000}]}
                    """.formatted(org, supplier, book);
            mockMvc.perform(post("/api/book-orders").session(admin).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON).content(order)).andExpect(status().isCreated());
            String bookChange = """
                    {"name":"%s revised","listPrice":"0","active":false,"version":0}
                    """.formatted(title);
            mockMvc.perform(put(bookPath).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(bookChange)).andExpect(status().isNoContent());
            mockMvc.perform(put(bookPath).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(bookChange)).andExpect(status().isConflict());
            mockMvc.perform(put(supplierPath).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"New " + supplier + "\",\"active\":false,\"version\":0}"))
                    .andExpect(status().isNoContent());
            mockMvc.perform(get(suppliers).session(admin).param("keyword", supplier.toString()).param("active","false"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].version").value(1));
            String options = mockMvc.perform(get("/api/book-orders/options").session(admin)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(options).doesNotContain(book.toString(), supplier.toString());
            mockMvc.perform(get("/api/book-orders").session(admin).param("keyword",vendor))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].supplierName").value(vendor));
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT title_snapshot=? AND list_price=12000 AND amount=20000
                    FROM edu.book_order_item WHERE book_id=?
                    """, Boolean.class, title, book)).isTrue();
        } finally {
            jdbcTemplate.update("DELETE FROM edu.book_order_item WHERE book_id=?", book);
            jdbcTemplate.update("DELETE FROM edu.book_order WHERE organization_id=?", org);
            jdbcTemplate.update("DELETE FROM edu.supplier WHERE id=?", supplier);
            jdbcTemplate.update("DELETE FROM edu.book WHERE id=?", book);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id=?", org);
        }
    }

    @Test
    void bookOrderItemsEditOnlyDraftsAndKeepRemovedLinesOutOfTotals() throws Exception {
        UUID org = UUID.randomUUID();
        UUID supplier = UUID.randomUUID();
        UUID book = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID empty = UUID.randomUUID();
        UUID retained = UUID.randomUUID();
        UUID removed = UUID.randomUUID();
        UUID emptyItem = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '가상 품목수정 기관')", org);
        jdbcTemplate.update("INSERT INTO edu.supplier (id, name) VALUES (?, '가상 품목 공급처')", supplier);
        jdbcTemplate.update("INSERT INTO edu.book (id, title, active) VALUES (?, '추가할 가상 교재', true)", book);
        jdbcTemplate.update("""
                INSERT INTO edu.book_order(id, organization_id, supplier_id, business_year)
                VALUES (?, ?, ?, 2026), (?, ?, ?, 2026)
                """, first, org, supplier, empty, org, supplier);
        jdbcTemplate.update("""
                INSERT INTO edu.book_order_item(id, order_id, title_snapshot, quantity, unit_price)
                VALUES (?, ?, '유지할 가상 교재', 1, 25), (?, ?, '제거할 가상 교재', 3, 400),
                    (?, ?, '모두 제거할 교재', 1, 1)
                """, retained, first, removed, first, emptyItem, empty);
        UUID staffId = createSeedUser("items.staff", "가상 품목 담당자", "TestPass!2026#", false, "STAFF");
        jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", staffId, org);

        try {
            var admin = loginAs("admin.tester", "TestPass!2026#");
            var secondAdmin = loginAs("admin.tester", "TestPass!2026#");
            var staff = loginAs("items.staff", "TestPass!2026#");
            String endpoint = "/api/book-orders/" + first + "/items";
            mockMvc.perform(get(endpoint).session(staff)).andExpect(status().isForbidden());
            mockMvc.perform(get(endpoint).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.items.length()").value(2));

            String edit = """
                    {"version":0,"items":[{"id":"%s","quantity":2,"unitPrice":"200"},
                        {"bookId":"%s","quantity":3,"unitPrice":"100"}]}
                    """.formatted(retained, book);
            mockMvc.perform(patch(endpoint).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(edit.replace(book.toString(), UUID.randomUUID().toString())))
                    .andExpect(status().isUnprocessableEntity());
            assertThat(jdbcTemplate.queryForObject("SELECT quantity FROM edu.book_order_item WHERE id = ?", Integer.class, retained))
                    .isEqualTo(1);
            assertThat(jdbcTemplate.queryForObject("SELECT version FROM edu.book_order WHERE id = ?", Long.class, first)).isZero();
            assertThat(jdbcTemplate.queryForObject("SELECT removed_at IS NULL FROM edu.book_order_item WHERE id = ?", Boolean.class, removed))
                    .isTrue();

            var start = new CyclicBarrier(2);
            try (var workers = Executors.newFixedThreadPool(2)) {
                var a = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mockMvc.perform(patch(endpoint).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(edit)).andReturn().getResponse().getStatus();
                });
                var b = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mockMvc.perform(patch(endpoint).session(secondAdmin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content(edit)).andReturn().getResponse().getStatus();
                });
                assertThat(List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(204, 409);
            }
            assertThat(jdbcTemplate.queryForObject("SELECT removed_at IS NOT NULL FROM edu.book_order_item WHERE id = ?", Boolean.class, removed))
                    .isTrue();
            mockMvc.perform(get(endpoint).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(1)).andExpect(jsonPath("$.items.length()").value(2));

            String confirm = "{\"version\":1,\"status\":\"CONFIRMED\",\"orderDate\":\"2026-01-01\"}";
            mockMvc.perform(patch("/api/book-orders/" + first).session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(confirm)).andExpect(status().isNoContent());
            mockMvc.perform(patch(endpoint).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(edit.replace("\"version\":0", "\"version\":2"))).andExpect(status().isConflict());
            mockMvc.perform(get("/api/book-orders").session(admin).param("keyword", "가상 품목수정 기관"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totals.netBookCost").value("700"));

            mockMvc.perform(patch("/api/book-orders/" + empty + "/items").session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"items\":[]}"))
                    .andExpect(status().isNoContent());
            mockMvc.perform(patch("/api/book-orders/" + empty).session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(confirm))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.code").value("BOOK_ORDER_CONFIRMATION_INCOMPLETE"));
        } finally {
            jdbcTemplate.update("DELETE FROM edu.book_order_item WHERE order_id IN (?, ?)", first, empty);
            jdbcTemplate.update("DELETE FROM edu.book_order WHERE id IN (?, ?)", first, empty);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.supplier WHERE id = ?", supplier);
            jdbcTemplate.update("DELETE FROM edu.book WHERE id = ?", book);
        }
    }

    @Test
    void platformBillingKeepsContractAndCashSeparateAndProtectsConcurrentBalances() throws Exception {
        UUID org = UUID.randomUUID();
        UUID contract = UUID.randomUUID();
        UUID otherContract = UUID.randomUUID();
        UUID draft = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '가상 청구 기관')", org);
        jdbcTemplate.update("""
                INSERT INTO edu.platform_contract (id, organization_id, business_year, service_name, revenue)
                VALUES (?, ?, 2026, '가상 청구 서비스', 9999), (?, ?, 2026, '다른 가상 계약', 70)
                """, contract, org, otherContract, org);
        jdbcTemplate.update("INSERT INTO edu.invoice (id, platform_contract_id, amount, status) VALUES (?, ?, 400, 'DRAFT')",
                draft, contract);
        UUID finance = createSeedUser("billing.finance", "가상 재무 담당자", "TestPass!2026#", false, "FINANCE");
        String base = "/api/platform-contracts/" + contract + "/billing";
        String invoices = base + "/invoices";
        var admin = loginAs("admin.tester", "TestPass!2026#");

        try {
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            var billing = loginAs("billing.finance", "TestPass!2026#");
            mockMvc.perform(get(base).session(viewer)).andExpect(status().isForbidden());
            mockMvc.perform(get(base).session(billing)).andExpect(status().isNotFound());
            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", finance, org);

            String invoiceBody = """
                    {"invoiceNo":"가상-청구-01","issuedOn":"2026-01-01","dueDate":"2026-01-31","amount":"100"}
                    """;
            UUID invoiceKey = UUID.randomUUID();
            var invoiceResult = mockMvc.perform(post(invoices).session(billing).with(csrf()).header("Idempotency-Key", invoiceKey)
                    .contentType(MediaType.APPLICATION_JSON).content(invoiceBody)).andExpect(status().isCreated()).andReturn();
            String invoiceId = objectMapper.readTree(invoiceResult.getResponse().getContentAsString()).get("id").asString();
            mockMvc.perform(post(invoices).session(billing).with(csrf()).header("Idempotency-Key", invoiceKey)
                    .contentType(MediaType.APPLICATION_JSON).content(invoiceBody))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(invoiceId));

            String receipts = invoices + "/" + invoiceId + "/receipts";
            String partial = "{\"receivedAt\":\"2026-01-05T12:00+09:00\",\"amount\":\"60\"}";
            var wrongContract = "/api/platform-contracts/" + otherContract + "/billing/invoices/" + invoiceId + "/receipts";
            mockMvc.perform(post(wrongContract).session(admin).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON).content(partial)).andExpect(status().isNotFound());
            mockMvc.perform(post(invoices + "/" + draft + "/receipts").session(admin).with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(partial))
                    .andExpect(status().isConflict());

            var anotherAdmin = loginAs("admin.tester", "TestPass!2026#");
            UUID firstKey = UUID.randomUUID();
            UUID secondKey = UUID.randomUUID();
            UUID winningKey;
            var start = new CyclicBarrier(2);
            try (var workers = Executors.newFixedThreadPool(2)) {
                var first = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return postBookPayment(receipts, admin, firstKey, partial).getResponse().getStatus();
                });
                var second = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return postBookPayment(receipts, anotherAdmin, secondKey, partial).getResponse().getStatus();
                });
                int firstStatus = first.get(15, TimeUnit.SECONDS);
                int secondStatus = second.get(15, TimeUnit.SECONDS);
                assertThat(List.of(firstStatus, secondStatus)).containsExactlyInAnyOrder(201, 409);
                winningKey = firstStatus == 201 ? firstKey : secondKey;
            }
            var replay = postBookPayment(receipts, admin, winningKey, partial);
            assertThat(replay.getResponse().getStatus()).isEqualTo(201);
            UUID receiptId = UUID.fromString(objectMapper.readTree(replay.getResponse().getContentAsString()).get("id").asString());
            assertThat(postBookPayment(receipts, admin, UUID.randomUUID(), partial.replace("60", "40"))
                    .getResponse().getStatus()).isEqualTo(201);
            mockMvc.perform(get(base).session(admin))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.contractAmount").value("9999"))
                    .andExpect(jsonPath("$.billed").value("100"))
                    .andExpect(jsonPath("$.received").value("100"))
                    .andExpect(jsonPath("$.receivable").value("0"))
                    .andExpect(jsonPath("$.receipts.length()").value(2));

            jdbcTemplate.update("""
                    INSERT INTO edu.receipt (amount, received_at, status, reversed_receipt_id)
                    VALUES (60, now(), 'CONFIRMED', ?)
                    """, receiptId);
            mockMvc.perform(get(base).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.received").value("40")).andExpect(jsonPath("$.receivable").value("60"));

            var secondInvoiceResult = mockMvc.perform(post(invoices).session(admin).with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                    .content(invoiceBody.replace("가상-청구-01", "가상-청구-02").replace("100", "80")))
                    .andExpect(status().isCreated()).andReturn();
            String secondInvoice = objectMapper.readTree(secondInvoiceResult.getResponse().getContentAsString()).get("id").asString();
            String batchEndpoint = base + "/receipts";
            String split = platformBatch(invoiceId, secondInvoice, 50, 30);
            assertThat(postBookPayment(batchEndpoint, admin, UUID.randomUUID(), split.replace("\"80\"", "\"81\""))
                    .getResponse().getStatus()).isEqualTo(409);
            UUID batchKey = UUID.randomUUID();
            var splitResult = postBookPayment(batchEndpoint, admin, batchKey, split);
            assertThat(splitResult.getResponse().getStatus()).isEqualTo(201);
            assertThat(postBookPayment(batchEndpoint, admin, batchKey, split).getResponse().getContentAsString())
                    .isEqualTo(splitResult.getResponse().getContentAsString());
            String splitReceipt = objectMapper.readTree(splitResult.getResponse().getContentAsString()).get("id").asString();
            String adjustInvoice = invoices + "/" + secondInvoice + "/adjustments";
            assertThat(postBookPayment(adjustInvoice, admin, UUID.randomUUID(), "{\"reason\":\"가상 취소\"}")
                    .getResponse().getStatus()).isEqualTo(409);

            String adjustReceipt = base + "/receipts/" + splitReceipt + "/adjustments";
            String invalidCorrection = "{\"reason\":\"잔액 초과\",\"replacement\":" + platformBatch(invoiceId, secondInvoice, 61, 1) + "}";
            assertThat(postBookPayment(adjustReceipt, admin, UUID.randomUUID(), invalidCorrection)
                    .getResponse().getStatus()).isEqualTo(409);
            mockMvc.perform(get(base).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.received").value("120"));

            String correction = "{\"reason\":\"가상 분할 입금 정정\",\"replacement\":" + platformBatch(invoiceId, secondInvoice, 10, 20) + "}";
            UUID adjustmentKey = UUID.randomUUID();
            var correctionStart = new CyclicBarrier(2);
            try (var workers = Executors.newFixedThreadPool(2)) {
                var first = workers.submit(() -> {
                    correctionStart.await(10, TimeUnit.SECONDS);
                    return postBookPayment(adjustReceipt, admin, adjustmentKey, correction).getResponse().getStatus();
                });
                var second = workers.submit(() -> {
                    correctionStart.await(10, TimeUnit.SECONDS);
                    return postBookPayment(adjustReceipt, anotherAdmin, adjustmentKey, correction).getResponse().getStatus();
                });
                assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))).containsExactly(201, 201);
            }
            var corrected = mockMvc.perform(get(base).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.received").value("70")).andReturn();
            var receiptRows = objectMapper.readTree(corrected.getResponse().getContentAsString()).get("receipts");
            String replacementReceipt = null;
            for (int index = 0; index < receiptRows.size(); index++) {
                var row = receiptRows.get(index);
                if (splitReceipt.equals(row.get("id").asString())) {
                    assertThat(row.get("effective").asBoolean()).isFalse();
                    replacementReceipt = row.get("replacementId").asString();
                }
            }
            assertThat(replacementReceipt).isNotBlank();
            assertThat(postBookPayment(base + "/receipts/" + replacementReceipt + "/adjustments", admin, UUID.randomUUID(),
                    "{\"reason\":\"가상 입금 취소\"}").getResponse().getStatus()).isEqualTo(201);

            UUID invoiceAdjustmentKey = UUID.randomUUID();
            String invoiceCorrection = "{\"reason\":\"가상 청구 정정\",\"replacement\":"
                    + invoiceBody.replace("가상-청구-01", "가상-청구-03").replace("100", "90") + "}";
            assertThat(postBookPayment(adjustInvoice, admin, invoiceAdjustmentKey, invoiceCorrection).getResponse().getStatus())
                    .isEqualTo(201);
            assertThat(postBookPayment(adjustInvoice, admin, invoiceAdjustmentKey, invoiceCorrection).getResponse().getStatus())
                    .isEqualTo(201);
            mockMvc.perform(get(base).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.billed").value("190")).andExpect(jsonPath("$.received").value("40"))
                    .andExpect(jsonPath("$.receivable").value("150"));
            UUID correctedInvoice = jdbcTemplate.queryForObject("""
                    SELECT replacement_id FROM edu.platform_invoice_adjustment WHERE original_id = ?
                    """, UUID.class, UUID.fromString(secondInvoice));
            // Only the first invoice would exceed its balance. The losing split must roll back in full.
            assertConcurrentPaymentStatuses(batchEndpoint, admin, anotherAdmin,
                    platformBatch(invoiceId, correctedInvoice.toString(), 40, 45),
                    platformBatch(correctedInvoice.toString(), invoiceId, 45, 40));
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT count(DISTINCT a.receipt_id) = 2 AND count(*) = 3
                        AND sum(a.amount) FILTER (WHERE a.invoice_id = ?) = 80
                        AND sum(a.amount) FILTER (WHERE a.invoice_id = ?) = 45
                    FROM edu.receipt_allocation a JOIN edu.invoice i ON i.id = a.invoice_id
                    WHERE i.platform_contract_id = ? AND NOT EXISTS (
                        SELECT 1 FROM edu.receipt r WHERE r.reversed_receipt_id = a.receipt_id AND r.status = 'CONFIRMED')
                    """, Boolean.class, UUID.fromString(invoiceId), correctedInvoice, contract)).isTrue();
            mockMvc.perform(get(base).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.contractAmount").value("9999"))
                    .andExpect(jsonPath("$.billed").value("190")).andExpect(jsonPath("$.received").value("125"))
                    .andExpect(jsonPath("$.receivable").value("65"));
        } finally {
            jdbcTemplate.update("""
                    DELETE FROM edu.platform_invoice_adjustment
                    WHERE original_id IN (SELECT id FROM edu.invoice WHERE platform_contract_id = ?)
                    """, contract);
            jdbcTemplate.update("""
                    DELETE FROM edu.platform_receipt_adjustment WHERE original_id IN (
                        SELECT a.receipt_id FROM edu.receipt_allocation a
                        JOIN edu.invoice i ON i.id = a.invoice_id WHERE i.platform_contract_id = ?)
                    """, contract);
            jdbcTemplate.update("""
                    DELETE FROM edu.receipt WHERE reversed_receipt_id IN (
                        SELECT a.receipt_id FROM edu.receipt_allocation a
                        JOIN edu.invoice i ON i.id = a.invoice_id WHERE i.platform_contract_id = ?)
                    """, contract);
            jdbcTemplate.update("""
                    WITH removed AS (
                        DELETE FROM edu.receipt_allocation a USING edu.invoice i
                        WHERE a.invoice_id = i.id AND i.platform_contract_id = ? RETURNING a.receipt_id
                    )
                    DELETE FROM edu.receipt WHERE id IN (SELECT receipt_id FROM removed)
                    """, contract);
            jdbcTemplate.update("DELETE FROM edu.invoice WHERE platform_contract_id IN (?, ?)", contract, otherContract);
            jdbcTemplate.update("DELETE FROM edu.platform_contract WHERE id IN (?, ?)", contract, otherContract);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    private static String platformBatch(String firstInvoice, String secondInvoice, int firstAmount, int secondAmount) {
        return """
                {"receivedAt":"2026-01-06T12:00+09:00","amount":"%d","allocations":[
                    {"invoiceId":"%s","amount":"%d"},{"invoiceId":"%s","amount":"%d"}]}
                """.formatted(firstAmount + secondAmount, firstInvoice, firstAmount, secondInvoice, secondAmount);
    }

    @Test
    void platformProductManagementPreservesContractNamesAndRestrictsInactiveSelection() throws Exception {
        UUID org = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '가상 상품 기관')", org);
        String products = "/api/platform-products";
        String original = "{\"name\":\"  가상 상품 최초명  \"}";
        UUID key = UUID.randomUUID();

        try {
            var admin = loginAs("admin.tester", "TestPass!2026#");
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            mockMvc.perform(get(products).session(viewer)).andExpect(status().isForbidden());
            mockMvc.perform(post(products).session(viewer).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON).content(original)).andExpect(status().isForbidden());

            var result = mockMvc.perform(post(products).session(admin).with(csrf()).header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON).content(original)).andExpect(status().isCreated()).andReturn();
            String productId = objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asString();
            mockMvc.perform(post(products).session(admin).with(csrf()).header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON).content(original)).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(productId));
            mockMvc.perform(post(products).session(admin).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON).content(original)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("PLATFORM_PRODUCT_DUPLICATE"));

            String contracts = "/api/platform-contracts";
            String linked = "{\"organizationId\":\"%s\",\"businessYear\":2026,\"productId\":\"%s\"}".formatted(org, productId);
            var initialContract = mockMvc.perform(post(contracts).session(admin).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON).content(linked)).andExpect(status().isCreated()).andReturn();
            String contractId = objectMapper.readTree(initialContract.getResponse().getContentAsString()).get("id").asString();
            String change = "{\"version\":0,\"name\":\"가상 상품 변경명\",\"active\":false}";
            mockMvc.perform(patch(products + "/" + productId).session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(change)).andExpect(status().isNoContent());
            mockMvc.perform(patch(products + "/" + productId).session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content(change)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("PLATFORM_PRODUCT_STALE"));
            mockMvc.perform(get(products).session(admin).param("keyword", "가상 상품 변경명"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].active").value(false));
            mockMvc.perform(get(contracts).session(admin).param("keyword", "가상 상품 최초명"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].serviceName").value("가상 상품 최초명"));
            var options = mockMvc.perform(get(contracts + "/options").session(admin))
                    .andExpect(status().isOk()).andReturn();
            var available = objectMapper.readTree(options.getResponse().getContentAsString()).get("products");
            for (int index = 0; index < available.size(); index++) {
                assertThat(available.get(index).get("id").asString()).isNotEqualTo(productId);
            }
            mockMvc.perform(post(contracts).session(admin).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON).content(linked)).andExpect(status().isUnprocessableEntity());
            mockMvc.perform(patch(contracts + "/" + contractId).session(admin).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"contract\":" + linked + "}"))
                    .andExpect(status().isNoContent());
            mockMvc.perform(get(contracts + "/" + contractId).session(admin))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.productName").value("가상 상품 최초명"));
        } finally {
            jdbcTemplate.update("DELETE FROM edu.platform_contract WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.platform_product WHERE name IN ('가상 상품 최초명', '가상 상품 변경명')");
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    @Test
    void platformDashboardRevenueKeepsMissingPeriodsAndRespectsScope() throws Exception {
        int year = 2190;
        UUID org = UUID.randomUUID();
        UUID outside = UUID.randomUUID();
        UUID financeId = createSeedUser("platform.dash", "가상 재무 담당", "TestPass!2026#", false, "FINANCE");
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (?)", year);
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (?, 'WINTER', DATE '2190-01-01', DATE '2190-02-28', 1)
                """, year);
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '가상 계약 기관'), (?, '가상 외부 기관')",
                org, outside);
        jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", financeId, org);
        try {
            jdbcTemplate.update("""
                    INSERT INTO edu.platform_contract (organization_id, business_year, service_name, start_date, status, revenue)
                    VALUES (?, ?, '가상 정액 계약', DATE '2190-02-28', '확정', 999999999999999999),
                           (?, ?, '가상 미입력 계약', DATE '2190-01-01', '확정', NULL),
                           (?, ?, '가상 시작일 미정 계약', NULL, '완료', 3),
                           (?, ?, '가상 취소 계약', DATE '2190-02-28', '취소', 5),
                           (?, ?, '가상 외부 계약', DATE '2190-02-28', '확정', 7)
                    """, org, year, org, year, org, year, org, year, outside, year);
            var finance = loginAs("platform.dash", "TestPass!2026#");
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            String endpoint = "/api/dashboard/platform-revenue";
            mockMvc.perform(get(endpoint).session(viewer)).andExpect(status().isForbidden());
            mockMvc.perform(get(endpoint).session(finance).param("year", String.valueOf(year)).param("season", "WINTER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.revenue").value("999999999999999999"))
                    .andExpect(jsonPath("$.missingRevenueCount").value(1))
                    .andExpect(jsonPath("$.unclassifiedCount").value(0));
            mockMvc.perform(get(endpoint).session(finance).param("year", String.valueOf(year)).param("season", "UNCLASSIFIED"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.revenue").value("3"))
                    .andExpect(jsonPath("$.unclassifiedCount").value(1));
            mockMvc.perform(get(endpoint).session(finance).param("year", String.valueOf(year)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.revenue").value("1000000000000000002"));
            mockMvc.perform(get("/api/platform-contracts").session(finance).param("year", String.valueOf(year)).param("size", "1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.totals.revenue").value("1000000000000000002"))
                    .andExpect(jsonPath("$.missingCounts.revenue").value(1));
            mockMvc.perform(get("/api/platform-contracts").session(finance).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(4))
                    .andExpect(jsonPath("$.totals.revenue").value("1000000000000000002"));
            mockMvc.perform(get("/api/platform-contracts").session(finance).param("organizationId", outside.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0))
                    .andExpect(jsonPath("$.totals.revenue").doesNotExist());
        } finally {
            jdbcTemplate.update("DELETE FROM edu.platform_contract WHERE business_year = ?", year);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE user_id = ?", financeId);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id IN (?, ?)", org, outside);
            jdbcTemplate.update("DELETE FROM edu.education_season WHERE business_year = ?", year);
            jdbcTemplate.update("DELETE FROM edu.education_year WHERE business_year = ?", year);
        }
    }

    @Test
    void courseSettlementDelayUsesConfirmedDatesAndProtectsFinanceFilter() throws Exception {
        UUID org = UUID.randomUUID();
        LocalDate today = kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate.today();
        LocalDate past = today.minusMonths(4);
        UUID delayed = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '가상 정산 지연 기관')", org);
        jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", viewerId, org);
        try {
            jdbcTemplate.update("""
                    INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code,
                        start_date, end_date, schedule_status, status, settlement_status)
                    SELECT id, ?, title, 2026, 'WINTER', finish, finish, schedule, lifecycle, settlement
                    FROM (VALUES
                        (?, '가상 지연', ?::date, 'CONFIRMED', 'ENDED', 'UNKNOWN'),
                        (gen_random_uuid(), '가상 완료', ?::date, 'CONFIRMED', 'ENDED', 'COMPLETE'),
                        (gen_random_uuid(), '가상 취소', ?::date, 'CONFIRMED', 'CANCELLED', 'UNKNOWN'),
                        (gen_random_uuid(), '가상 미확정', ?::date, 'UNCONFIRMED', 'ENDED', 'UNKNOWN'),
                        (gen_random_uuid(), '가상 기한 전', ?::date, 'CONFIRMED', 'ENDED', 'BILLED')
                    ) fixture(id, title, finish, schedule, lifecycle, settlement)
                    """, org, delayed, past, past, past, past, today.minusMonths(2));
            jdbcTemplate.update("""
                    UPDATE edu.course_run SET revenue = 999999999999999999, contracted_instructor_fee = 0 WHERE id = ?
                    """, delayed);
            jdbcTemplate.update("""
                    UPDATE edu.course_run SET revenue = 300, contracted_instructor_fee = 200
                    WHERE organization_id = ? AND status = 'CANCELLED'
                    """, org);
            var admin = loginAs("admin.tester", "TestPass!2026#");
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            String endpoint = "/api/course-runs";
            String keyword = "가상 정산 지연 기관";
            jdbcTemplate.update("""
                    INSERT INTO edu.task (run_id, task_type, due_date, status, dedup_key)
                    SELECT id, 'RESULT_REPORT', CURRENT_DATE + 7, 'PLANNED', 'delay-test-' || id::text
                    FROM edu.course_run WHERE organization_id = ?
                    """, org);
            mockMvc.perform(get("/api/tasks").session(admin).param("keyword", keyword).param("settlementDelayedOnly", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].settlementDelayed").value(true))
                    .andExpect(jsonPath("$.rows[0].overdue").value(false));
            mockMvc.perform(get("/api/tasks").session(viewer).param("runId", delayed.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].settlementDelayed").doesNotExist());
            mockMvc.perform(get("/api/tasks").session(viewer).param("settlementDelayedOnly", "true"))
                    .andExpect(status().isForbidden());
            String taskCsv = mockMvc.perform(get("/api/tasks/export").session(admin).param("keyword", keyword)
                            .param("settlementDelayedOnly", "true").param("columns", "subject,settlementDelayed"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(taskCsv).contains("가상 지연", "정산 지연").doesNotContain("가상 완료", "가상 취소");
            mockMvc.perform(get(endpoint).session(admin).param("keyword", keyword).param("settlementDelayedOnly", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].id").value(delayed.toString()))
                    .andExpect(jsonPath("$.rows[0].settlementDelayed").value(true));
            String dashboard = "/api/dashboard/settlement-delays";
            mockMvc.perform(get(dashboard).session(admin).param("year", "2026").param("season", "WINTER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(1));
            mockMvc.perform(get(dashboard).session(admin).param("year", "2026").param("season", "SUMMER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(0));
            mockMvc.perform(get(dashboard).session(viewer)).andExpect(status().isForbidden());
            String financeDashboard = "/api/dashboard/education-finance";
            jdbcTemplate.update("UPDATE edu.course_run SET owner_id = ? WHERE id = ?", adminId, delayed);
            UUID followUp = UUID.randomUUID();
            jdbcTemplate.update("""
                    INSERT INTO edu.task (id, run_id, task_type, due_date, owner_id, status, dedup_key)
                    VALUES (?, ?, 'PAYMENT_RECEIPT', CURRENT_DATE, ?, 'PLANNED', ?)
                    """, followUp, delayed, adminId, "CONTRACT_DEADLINE:" + delayed + ":PAYMENT_RECEIPT");
            mockMvc.perform(get(financeDashboard).session(admin).param("year", "2026").param("season", "WINTER"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.revenue").value("999999999999999999"))
                    .andExpect(jsonPath("$.contractedInstructorFee").value("0"))
                    .andExpect(jsonPath("$.missingRevenueCount").value(3))
                    .andExpect(jsonPath("$.missingContractedInstructorFeeCount").value(3))
                    .andExpect(jsonPath("$.settlementDelayedCount").value(1))
                    .andExpect(jsonPath("$.unsettledCount").value(3))
                    .andExpect(jsonPath("$.myUnsettledCount").value(1))
                    .andExpect(jsonPath("$.myUnpaidCount").doesNotExist())
                    .andExpect(jsonPath("$.unpaidCount").doesNotExist());
            mockMvc.perform(get(endpoint).session(admin).param("mine", "true").param("issue", "UNSETTLED"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].id").value(delayed.toString()))
                    .andExpect(jsonPath("$.rows[0].followUpStatus").value("PLANNED"));
            mockMvc.perform(patch("/api/tasks/" + followUp).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"version\":0,\"status\":\"COMPLETED\"}")).andExpect(status().is2xxSuccessful());
            mockMvc.perform(get(endpoint).session(admin).param("mine", "true").param("issue", "UNSETTLED"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].followUpStatus").value("COMPLETED"));
            var mineCsv = mockMvc.perform(get(endpoint + "/export").session(admin).param("mine", "true")
                            .param("issue", "UNSETTLED").param("columns", "courseName"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(mineCsv).contains("가상 지연").doesNotContain("가상 미확정", "가상 기한 전");
            mockMvc.perform(get(endpoint).session(admin).param("keyword", keyword).param("issue", "UNSETTLED"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(3));
            mockMvc.perform(get(endpoint).session(admin).param("issue", "UNPAID")).andExpect(status().isForbidden());
            mockMvc.perform(get(endpoint).session(viewer).param("issue", "UNSETTLED")).andExpect(status().isForbidden());
            mockMvc.perform(get(financeDashboard).session(admin).param("year", "2026").param("season", "SUMMER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.revenue").doesNotExist())
                    .andExpect(jsonPath("$.missingRevenueCount").value(0));
            mockMvc.perform(get(financeDashboard).session(viewer)).andExpect(status().isForbidden());
            String comparison = financeDashboard + "/seasons";
            mockMvc.perform(get(comparison).session(admin).param("year", "2026"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.seasonCode == 'WINTER')].revenue")
                            .value(contains("999999999999999999")));
            mockMvc.perform(get(comparison).session(admin).param("year", "2199"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].seasonCode").doesNotExist())
                    .andExpect(jsonPath("$[0].revenue").doesNotExist())
                    .andExpect(jsonPath("$[0].missingRevenueCount").value(0));
            mockMvc.perform(get(comparison).session(viewer).param("year", "2026")).andExpect(status().isForbidden());
            String annual = financeDashboard + "/years";
            mockMvc.perform(get(annual).session(admin).param("year", "2030"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.businessYear == 2026)].revenue")
                            .value(contains("999999999999999999")));
            mockMvc.perform(get(annual).session(admin).param("year", "2031"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
            mockMvc.perform(get(annual).session(viewer).param("year", "2030")).andExpect(status().isForbidden());
            mockMvc.perform(get(endpoint).session(admin).param("keyword", keyword).param("size", "0"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totals.revenue").value("999999999999999999"))
                    .andExpect(jsonPath("$.totals.contractedInstructorFee").value("0"))
                    .andExpect(jsonPath("$.missingCounts.revenue").value(3));
            mockMvc.perform(get(endpoint).session(viewer).param("keyword", keyword))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(5))
                    .andExpect(jsonPath("$.rows[0].settlementDelayed").doesNotExist())
                    .andExpect(jsonPath("$.totals.revenue").doesNotExist());
            mockMvc.perform(get(endpoint).session(viewer).param("settlementDelayedOnly", "true"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(endpoint).session(admin).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(5))
                    .andExpect(jsonPath("$.totals.revenue").value("999999999999999999"));
            mockMvc.perform(get(endpoint).session(admin).param("organizationId", UUID.randomUUID().toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get(endpoint).session(viewer).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(5))
                    .andExpect(jsonPath("$.totals.revenue").doesNotExist());
            mockMvc.perform(get(endpoint).session(loginAs("auditor.tester", "TestPass!2026#"))
                            .param("organizationId", org.toString()))
                    .andExpect(status().isForbidden());
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE user_id = ? AND organization_id = ?", viewerId, org);
            mockMvc.perform(get(endpoint).session(viewer).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            String settle = endpoint + "/" + delayed + "/settlement";
            String close = endpoint + "/" + delayed + "/status";
            String complete = "{\"version\":0,\"settlementStatus\":\"COMPLETE\"}";
            String checks = """
                    {"version":%d,"status":"CLOSED","operationsChecked":true,"billingChecked":true,
                     "receiptChecked":true,"paymentChecked":true}
                    """;
            mockMvc.perform(patch(settle).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(complete)).andExpect(status().isForbidden());
            mockMvc.perform(patch(close).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(checks.formatted(0))).andExpect(status().isForbidden());
            jdbcTemplate.update("INSERT INTO edu.role_permission VALUES ('SUPER_ADMIN','COURSE_RUN','SETTLE'),('SUPER_ADMIN','COURSE_RUN','APPROVE')");
            var approver = loginAs("super.tester", "TestPass!2026#");
            mockMvc.perform(patch(close).session(approver).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(checks.formatted(0))).andExpect(status().isConflict());
            mockMvc.perform(patch(settle).session(approver).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(complete)).andExpect(status().isOk()).andExpect(jsonPath("$.settlementDelayed").value(false))
                    .andExpect(jsonPath("$.settlementStatus").value("COMPLETE"));
            mockMvc.perform(patch(settle).session(approver).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(complete)).andExpect(status().isConflict());
            mockMvc.perform(patch(close).session(approver).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(checks.formatted(1).replace("\"paymentChecked\":true", "\"paymentChecked\":false")))
                    .andExpect(status().isConflict());
            mockMvc.perform(patch(close).session(approver).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content(checks.formatted(1))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT safe_details::text FROM edu.audit_event WHERE target_id = ?
                    AND action = 'COURSE_RUN_CLOSE_APPROVED' AND actor_id IS NOT NULL
                    """, String.class, delayed.toString()))
                    .contains("paymentChecked", "billingChecked", "receiptChecked", "operationsChecked");
            mockMvc.perform(put(endpoint + "/" + delayed).session(approver).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON).content("""
                            {"version":2,"organizationId":"%s","businessYear":2026,
                             "seasonCode":"WINTER","scheduleStatus":"UNCONFIRMED"}
                            """.formatted(org))).andExpect(status().isConflict());
            mockMvc.perform(patch(settle).session(approver).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"version\":2,\"settlementStatus\":\"PARTIAL\"}")).andExpect(status().isConflict());
            mockMvc.perform(get("/api/tasks").session(admin).param("keyword", keyword).param("settlementDelayedOnly", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get(endpoint).session(admin).param("keyword", keyword).param("settlementDelayedOnly", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get(dashboard).session(admin).param("year", "2026").param("season", "WINTER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(0));
            // Equal amounts on different runs both count. A cancelled run with the same amounts does not.
            assertThat(jdbcTemplate.update("""
                    UPDATE edu.course_run SET revenue = 300, contracted_instructor_fee = 200
                    WHERE organization_id = ? AND settlement_status = 'COMPLETE'
                    """, org)).isEqualTo(2);
            mockMvc.perform(get(financeDashboard).session(admin).param("year", "2026").param("season", "WINTER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.settlementDelayedCount").value(0))
                    .andExpect(jsonPath("$.myUnsettledCount").value(0))
                    .andExpect(jsonPath("$.revenue").value("600"))
                    .andExpect(jsonPath("$.contractedInstructorFee").value("400"))
                    .andExpect(jsonPath("$.missingRevenueCount").value(2))
                    .andExpect(jsonPath("$.missingContractedInstructorFeeCount").value(2));
            mockMvc.perform(get(endpoint).session(admin).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(5))
                    .andExpect(jsonPath("$.totalCount").value(5))
                    .andExpect(jsonPath("$.totals.revenue").value("600"))
                    .andExpect(jsonPath("$.totals.contractedInstructorFee").value("400"));
        } finally {
            jdbcTemplate.update("DELETE FROM edu.role_permission WHERE role_code='SUPER_ADMIN' AND resource='COURSE_RUN' AND action IN ('SETTLE','APPROVE')");
            jdbcTemplate.update("DELETE FROM edu.task WHERE run_id IN (SELECT id FROM edu.course_run WHERE organization_id = ?)", org);
            jdbcTemplate.update("DELETE FROM edu.course_run WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    @Test
    void sortsCourseRunsBeforeSelectingAPageAndKeepsUndatedRunsLast() throws Exception {
        var session = loginAs("super.tester", "TestPass!2026#");
        UUID org = UUID.randomUUID();
        String prefix = "가상 정렬 " + org;
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?)", org, prefix);
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2110) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2110, 'WINTER', DATE '2110-01-01', DATE '2110-02-28', 1) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("""
                INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code, revenue,
                    contracted_instructor_fee, start_date, end_date)
                SELECT gen_random_uuid(), ?, ? || ' ' || lpad(n::text, 2, '0'), 2110, 'WINTER', n * 100, n * 10,
                    CASE WHEN n < 21 THEN DATE '2110-01-01' + n END,
                    CASE WHEN n < 21 THEN DATE '2110-01-01' + n END
                FROM generate_series(1, 21) AS n
                """, org, prefix);

        String path = "/api/course-runs";
        mockMvc.perform(get(path).session(session).param("keyword", prefix).param("sort", "courseName,desc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(21))
                .andExpect(jsonPath("$.rows[0].courseName").value(prefix + " 21"))
                .andExpect(jsonPath("$.rows[19].courseName").value(prefix + " 02"));
        mockMvc.perform(get(path).session(session).param("keyword", prefix).param("sort", "courseName,desc").param("page", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.totals.revenue").value("23100"))
                .andExpect(jsonPath("$.totals.contractedInstructorFee").value("2310"))
                .andExpect(jsonPath("$.rows[0].courseName").value(prefix + " 01"));
        mockMvc.perform(get(path).session(session).param("keyword", prefix).param("sort", "startDate,desc").param("size", "0"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].courseName").value(prefix + " 20"))
                .andExpect(jsonPath("$.rows[20].courseName").value(prefix + " 21"));
        mockMvc.perform(get(path).session(session).param("keyword", prefix).param("sort", "revenue,desc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].courseName").value(prefix + " 01"));
    }

    @Test
    void educationLedgerTracksReturnsAndPaymentCorrections() throws Exception {
        var admin = loginAs("super.tester", "TestPass!2026#");
        var viewer = loginAs("viewer.tester", "TestPass!2026#");
        UUID org = UUID.randomUUID(), run = UUID.randomUUID(), order = UUID.randomUUID();
        UUID item = UUID.randomUUID(), payee = UUID.randomUUID(), payment = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '가상 원장 대조')", org);
        try {
            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", viewerId, org);
            jdbcTemplate.update("""
                    INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code,
                        planned_book_cost, instructor_payment_status) VALUES (?, ?, '원장 대조', 2026, 'WINTER', 500, 'UNKNOWN')
                    """, run, org);
            jdbcTemplate.update("INSERT INTO edu.role_permission VALUES ('SUPER_ADMIN','COURSE_RUN','APPROVE')");
            var closer = loginAs("super.tester", "TestPass!2026#");
            jdbcTemplate.update("""
                    UPDATE edu.course_run SET status='ENDED', settlement_status='COMPLETE', contracted_instructor_fee=150
                    WHERE id=?
                    """, run);
            String closePath = "/api/course-runs/" + run + "/status";
            String closeBody = """
                    {"version":0,"status":"CLOSED","operationsChecked":true,"billingChecked":true,
                     "receiptChecked":true,"paymentChecked":true}
                    """;
            mockMvc.perform(patch(closePath).session(closer).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(closeBody))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_CLOSE_LEDGER_CONFLICT"))
                    .andExpect(jsonPath("$.message").value("유효한 지급 원장이 없습니다. 강사료와 지급 정정 이력을 확인하세요."));
            String list = "/api/course-runs?keyword=원장";
            mockMvc.perform(get(list).session(admin).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].confirmedBookCost").doesNotExist())
                    .andExpect(jsonPath("$.rows[0].paymentLedgerStatus").doesNotExist());
            jdbcTemplate.update("""
                    INSERT INTO edu.book_order (id, run_id, organization_id, business_year, status, shipping_fee)
                    VALUES (?, ?, ?, 2026, 'CONFIRMED', 30)
                    """, order, run, org);
            jdbcTemplate.update("""
                    INSERT INTO edu.book_order_item (id, order_id, title_snapshot, quantity, unit_price)
                    VALUES (?, ?, 'A', 2, 100), (gen_random_uuid(), ?, 'B', 1, 50)
                    """, item, order, order);
            jdbcTemplate.update("""
                    INSERT INTO edu.return_item (item_id, quantity, refund_amount, return_fee, status)
                    VALUES (?, 1, 100, 10, 'CONFIRMED'), (?, 1, 100, 10, 'PENDING')
                    """, item, item);
            jdbcTemplate.update("INSERT INTO edu.payee (id, type, legal_name) VALUES (?, 'PERSON', '가상 원장 강사')", payee);
            jdbcTemplate.update("""
                    INSERT INTO edu.instructor_payment (id, run_id, organization_id, payee_id, business_year, season_code,
                        purpose, tax_mode, status, net_expected, actual_paid, paid_at, approved_by)
                    VALUES (?, ?, ?, ?, 2026, 'WINTER', '강의', 'EXEMPT', 'PAID', 100, 100, now(), ?),
                           (gen_random_uuid(), ?, ?, ?, 2026, 'WINTER', '보조', 'EXEMPT', 'APPROVED', 50, NULL, NULL, ?)
                    """, payment, run, org, payee, viewerId, run, org, payee, viewerId);
            mockMvc.perform(get(list).session(admin).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.rows[0].plannedBookCost").value(500))
                    .andExpect(jsonPath("$.rows[0].confirmedBookCost").value("190"))
                    .andExpect(jsonPath("$.rows[0].paymentLedgerStatus").value("PARTIAL"))
                    .andExpect(jsonPath("$.rows[0].instructorPaymentStatus").value("UNKNOWN"));
            mockMvc.perform(get(list).session(viewer).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.rows[0].confirmedBookCost").doesNotExist())
                    .andExpect(jsonPath("$.rows[0].paymentLedgerStatus").doesNotExist());
            var csv = mockMvc.perform(get("/api/course-runs/export").session(admin).param("organizationId", org.toString())
                            .param("columns", "confirmedBookCost", "paymentLedgerStatus"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(csv).contains("\"190\",\"부분 지급\"");
            String metrics = "/api/dashboard/education-finance";
            jdbcTemplate.update("UPDATE edu.course_run SET owner_id = ? WHERE id = ?", superAdminId, run);
            mockMvc.perform(get(metrics).session(closer).param("year", "2026").param("season", "WINTER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.unpaidCount").value(1))
                    .andExpect(jsonPath("$.myUnpaidCount").value(1))
                    .andExpect(jsonPath("$.bookMismatchCount").value(1))
                    .andExpect(jsonPath("$.paymentMismatchCount").value(0));
            jdbcTemplate.update("UPDATE edu.course_run SET owner_id = ? WHERE id = ?", adminId, run);
            mockMvc.perform(get(metrics).session(closer).param("year", "2026").param("season", "WINTER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.myUnpaidCount").value(0))
                    .andExpect(jsonPath("$.unpaidCount").value(1));
            for (String issue : List.of("UNPAID", "BOOK_MISMATCH")) {
                mockMvc.perform(get(list).session(closer).param("issue", issue).param("year", "2026").param("season", "WINTER"))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                        .andExpect(jsonPath("$.rows[0].id").value(run.toString()));
                mockMvc.perform(get(list).session(closer).param("issue", issue).param("season", "SUMMER"))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            }
            mockMvc.perform(patch(closePath).session(closer).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(closeBody))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_CLOSE_LEDGER_CONFLICT"));
            jdbcTemplate.update("""
                    INSERT INTO edu.instructor_payment (run_id, organization_id, payee_id, business_year, season_code,
                        purpose, tax_mode, status, reverse_of) VALUES (?, ?, ?, 2026, 'WINTER', '정정', 'EXEMPT', 'REVERSED', ?)
                    """, run, org, payee, payment);
            mockMvc.perform(get(list).session(admin).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].paymentLedgerStatus").value("APPROVED"));
            jdbcTemplate.update("""
                    UPDATE edu.instructor_payment SET status='PAID', actual_paid=49, paid_at=now()
                    WHERE run_id=? AND status='APPROVED'
                    """, run);
            mockMvc.perform(get(metrics).session(closer).param("year", "2026").param("season", "WINTER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.paymentMismatchCount").value(1));
            mockMvc.perform(get(list).session(closer).param("issue", "PAYMENT_MISMATCH"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1));
            mockMvc.perform(get(list).session(closer).param("issue", "UNPAID"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(patch(closePath).session(closer).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(closeBody))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COURSE_CLOSE_LEDGER_CONFLICT"));
            jdbcTemplate.update("UPDATE edu.instructor_payment SET actual_paid=net_expected WHERE run_id=? AND status='PAID'", run);
            mockMvc.perform(patch(closePath).session(closer).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(closeBody))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CLOSED"));
        } finally {
            jdbcTemplate.update("DELETE FROM edu.role_permission WHERE role_code='SUPER_ADMIN' AND resource='COURSE_RUN' AND action='APPROVE'");
            jdbcTemplate.update("DELETE FROM edu.instructor_payment WHERE run_id = ?", run);
            jdbcTemplate.update("DELETE FROM edu.payee WHERE id = ?", payee);
            jdbcTemplate.update("DELETE FROM edu.return_item WHERE item_id = ?", item);
            jdbcTemplate.update("DELETE FROM edu.book_order_item WHERE order_id = ?", order);
            jdbcTemplate.update("DELETE FROM edu.book_order WHERE id = ?", order);
            jdbcTemplate.update("DELETE FROM edu.course_run WHERE id = ?", run);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    @Test
    void csvExportsRespectColumnOrderScopeAndWholeSearchTotals() throws Exception {
        var admin = loginAs("super.tester", "TestPass!2026#");
        var viewer = loginAs("viewer.tester", "TestPass!2026#");
        UUID staffId = createSeedUser("csv.staff", "가상 출력 담당", "TestPass!2026#", false, "STAFF");
        var staff = loginAs("csv.staff", "TestPass!2026#");
        UUID firstTeacher = UUID.randomUUID();
        UUID secondTeacher = UUID.randomUUID();
        UUID financeId = createSeedUser("csv.finance", "가상 재무", "TestPass!2026#", false, "FINANCE");
        var finance = loginAs("csv.finance", "TestPass!2026#");
        UUID org = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '=csv-test')", org);
        try {
            jdbcTemplate.update("""
                    INSERT INTO edu.course_run (organization_id, course_name, business_year, season_code, status, revenue)
                    SELECT ?, 'csv-' || lpad(n::text, 3, '0'), 2026, 'WINTER', 'CONFIRMED',
                        CASE WHEN n = 1 THEN NULL ELSE 100 END FROM generate_series(1,501) n
                    """, org);
            String path = "/api/course-runs/export";
            mockMvc.perform(get(path).session(viewer).param("columns", "courseName")).andExpect(status().isForbidden());
            mockMvc.perform(get(path).session(staff).param("columns", "revenue")).andExpect(status().isForbidden());
            mockMvc.perform(get(path).session(admin).param("columns", "actions")).andExpect(status().isBadRequest());
            mockMvc.perform(get(path).session(admin).param("columns", "courseName", "courseName"))
                    .andExpect(status().isBadRequest());
            var scoped = mockMvc.perform(get(path).session(staff).param("columns", "courseName")
                            .param("keyword", "csv-")).andExpect(status().isOk()).andReturn();
            assertThat(scoped.getResponse().getContentAsString()).contains("검색 결과 0건").doesNotContain("csv-001");
            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", staffId, org);
            jdbcTemplate.update("""
                    UPDATE edu.course_run SET time_slot = '오전', lecture_hours = 2.5, headcount = 0,
                        delivery_mode = '대면', textbook_note = '가상 교재'
                    WHERE organization_id = ? AND course_name = 'csv-001'
                    """, org);
            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", financeId, org);
            jdbcTemplate.update("INSERT INTO edu.instructor (id, name) VALUES (?, '강사 A'), (?, '강사 B')", firstTeacher, secondTeacher);
            jdbcTemplate.update("""
                    UPDATE edu.course_run SET owner_id = ?, invoice_status = 'ISSUED', instructor_payment_status = 'PAID',
                        report_status = 'SUBMITTED', contract_status = 'SIGNED', performance_certificate_status = 'COMPLETE'
                    WHERE organization_id = ? AND course_name = 'csv-001'
                    """, staffId, org);
            for (UUID teacher : List.of(firstTeacher, secondTeacher)) {
                jdbcTemplate.update("""
                        INSERT INTO edu.assignment (run_id, instructor_id, fee_unit)
                        SELECT id, ?, 'UNKNOWN' FROM edu.course_run WHERE organization_id = ? AND course_name = 'csv-001'
                        """, teacher, org);
            }
            mockMvc.perform(get("/api/course-runs").session(staff).param("keyword", "csv-001"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.rows[0].instructorNames").value("강사 A, 강사 B"))
                    .andExpect(jsonPath("$.rows[0].invoiceStatus").doesNotExist())
                    .andExpect(jsonPath("$.rows[0].instructorPaymentStatus").doesNotExist());
            mockMvc.perform(get("/api/course-runs").session(finance).param("keyword", "csv-001"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].instructorNames").doesNotExist())
                    .andExpect(jsonPath("$.rows[0].invoiceStatus").value("ISSUED"));
            mockMvc.perform(get(path).session(staff).param("columns", "invoiceStatus")).andExpect(status().isForbidden());
            mockMvc.perform(get(path).session(finance).param("columns", "instructorNames")).andExpect(status().isForbidden());
            var courseCsv = mockMvc.perform(get(path).session(admin).param("keyword", "csv-001")
                            .param("columns", "instructorNames", "ownerName", "invoiceStatus", "instructorPaymentStatus",
                                    "reportStatus", "contractStatus", "performanceCertificateStatus"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(courseCsv).contains("강사 A, 강사 B", "가상 출력 담당", "발행", "지급 완료", "제출", "서명 완료", "완료");
            var details = mockMvc.perform(get(path).session(staff).param("keyword", "csv-001")
                            .param("columns", "timeSlot", "lectureHours", "headcount", "deliveryMode", "textbookNote"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertThat(details).contains("시간대", "강의시간", "인원", "교육방식", "교재", "오전", "2.5", "\"0\"", "대면", "가상 교재");
            var limited = mockMvc.perform(get(path).session(staff).param("columns", "courseName")
                            .param("keyword", "csv-001")).andExpect(status().isOk()).andReturn();
            assertThat(limited.getResponse().getContentAsString()).contains("csv-001", "검색 결과 1건")
                    .doesNotContain("csv-002", "전체 합계", "미확인");
            var result = mockMvc.perform(get(path).session(admin).param("organizationId", org.toString())
                            .param("year", "2026").param("season", "WINTER").param("sort", "courseName,desc")
                            .param("columns", "courseName", "organizationName", "revenue").param("page", "2"))
                    .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store")).andReturn();
            var lines = result.getResponse().getContentAsString().lines().toList();
            assertThat(lines).hasSize(505);
            assertThat(lines.getFirst()).isEqualTo("\uFEFF\"과정명\",\"기관\",\"매출\"");
            assertThat(lines.get(1)).isEqualTo("\"csv-501\",\"'=csv-test\",\"100\"");
            assertThat(lines.get(500)).isEqualTo("\"csv-002\",\"'=csv-test\",\"100\"");
            assertThat(lines.get(501)).isEqualTo("\"csv-001\",\"'=csv-test\",\"\"");
            assertThat(lines.get(502)).contains("검색 결과 501건");
            assertThat(lines.get(503)).isEqualTo("\"\",\"\",\"50000\"");
            assertThat(lines.getLast()).endsWith("\"미확인 1건\"");
            for (String[] menu : List.of(new String[]{"book-orders", "bookTitle"},
                    new String[]{"instructors", "skills"}, new String[]{"platform-contracts", "revenue"},
                    new String[]{"instructor-payments", "netExpected"}, new String[]{"tasks", "taskType"},
                    new String[]{"organizations", "name"}, new String[]{"admin/courses", "name"})) {
                String export = "/api/" + menu[0] + "/export";
                mockMvc.perform(get(export).session(viewer).param("columns", menu[1])).andExpect(status().isForbidden());
                mockMvc.perform(get(export).session(admin).param("columns", menu[1]).param("keyword", "csv-empty"))
                        .andExpect(status().isOk()).andExpect(header().string("Content-Type", "text/csv; charset=UTF-8"));
            }
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT count(*) FROM edu.audit_event WHERE action = 'GRID_EXPORT' AND target_type = 'COURSE_RUN'
                        AND safe_details->>'rowCount' = '501'
                    """, Integer.class)).isOne();
        } finally {
            jdbcTemplate.update("DELETE FROM edu.assignment WHERE instructor_id IN (?, ?)", firstTeacher, secondTeacher);
            jdbcTemplate.update("DELETE FROM edu.instructor WHERE id IN (?, ?)", firstTeacher, secondTeacher);
            jdbcTemplate.update("DELETE FROM edu.course_run WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    @Test
    void concurrentEducationTasksRespectYearBoundariesAndLeapDay() throws Exception {
        UUID org = UUID.randomUUID();
        UUID newYear = UUID.randomUUID();
        UUID yearEnd = UUID.randomUUID();
        UUID leap = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '업무 기한 경계 검증 기관')", org);
        try {
            // Business year and season are independent of the actual training dates.
            jdbcTemplate.update("""
                    INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code,
                        start_date, end_date, schedule_status, status)
                    VALUES (?, ?, '연초', 2026, 'WINTER', DATE '2026-01-01', DATE '2026-01-01', 'CONFIRMED', 'CONFIRMED'),
                           (?, ?, '연말', 2026, 'WINTER', DATE '2026-12-31', DATE '2026-12-31', 'CONFIRMED', 'RUNNING'),
                           (?, ?, '윤년', 2026, 'WINTER', DATE '2028-03-03', DATE '2028-03-03', 'CONFIRMED', 'ENDED')
                    """, newYear, org, yearEnd, org, leap, org);
            var gate = new CyclicBarrier(2);
            try (var pool = Executors.newFixedThreadPool(2)) {
                java.util.concurrent.Callable<Integer> sync = () -> {
                    gate.await(10, TimeUnit.SECONDS);
                    return educationTasks.synchronize();
                };
                var first = pool.submit(sync);
                var second = pool.submit(sync);
                first.get(30, TimeUnit.SECONDS);
                second.get(30, TimeUnit.SECONDS);
            }
            assertEducationDeadlines(newYear, "2025-12-18", "2025-12-25", "2025-12-29", "2026-01-08");
            assertEducationDeadlines(yearEnd, "2026-12-17", "2026-12-24", "2026-12-28", "2027-01-07");
            assertEducationDeadlines(leap, "2028-02-18", "2028-02-25", "2028-02-29", "2028-03-10");
        } finally {
            jdbcTemplate.update("DELETE FROM edu.task WHERE run_id IN (?, ?, ?)", newYear, yearEnd, leap);
            jdbcTemplate.update("DELETE FROM edu.course_run WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    private void assertEducationDeadlines(UUID run, String contract, String order, String preparation, String followUp) {
        var tasks = jdbcTemplate.query("""
                SELECT task_type, due_date, version FROM edu.task WHERE run_id = ?
                """, (rs, row) -> {
            assertThat(rs.getObject("version", Long.class)).isZero();
            return rs.getString("task_type") + "=" + rs.getObject("due_date", LocalDate.class);
        }, run);
        assertThat(tasks).containsExactlyInAnyOrder(
                "INSTRUCTOR_CONTRACT=" + contract, "BOOK_ORDER=" + order,
                "LMS_SETUP=" + preparation, "TRAINING_NOTICE=" + preparation,
                "ATTENDANCE_REVIEW=" + followUp, "COURSE_COMPLETION=" + followUp,
                "SATISFACTION_SURVEY=" + followUp, "RESULT_REPORT=" + followUp, "TAX_INVOICE=" + followUp);
    }

    @Test
    void educationTasksSynchronizeConfirmedSchedulesAndPreserveFinishedWork() throws Exception {
        UUID org = UUID.randomUUID();
        UUID confirmed = UUID.randomUUID();
        UUID tentative = UUID.randomUUID();
        UUID cancelled = UUID.randomUUID();
        LocalDate start = LocalDate.of(2026, 1, 20);
        LocalDate end = start.plusDays(3);
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1) ON CONFLICT DO NOTHING
                """);
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '자동 업무 검증 기관')", org);
        jdbcTemplate.update("""
                INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code,
                    start_date, end_date, schedule_status, status, owner_id)
                VALUES (?, ?, '확정 자동 업무 교육', 2026, 'WINTER', ?, ?, 'CONFIRMED', 'CONFIRMED', ?),
                    (?, ?, '미정 자동 업무 교육', 2026, 'WINTER', ?, ?, 'UNCONFIRMED', 'CONFIRMED', NULL),
                    (?, ?, '취소 자동 업무 교육', 2026, 'WINTER', ?, ?, 'CONFIRMED', 'CANCELLED', NULL)
                """, confirmed, org, start, end, adminId, tentative, org, start, end, cancelled, org, start, end);
        try {
            new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
                jdbcTemplate.execute("SET LOCAL ROLE edu_app");
                educationTasks.synchronize();
            });
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.task WHERE run_id = ?",
                    Integer.class, confirmed)).isEqualTo(9);
            assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM edu.task WHERE run_id IN (?, ?)",
                    Integer.class, tentative, cancelled)).isZero();
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT due_date FROM edu.task WHERE run_id = ? AND task_type = 'INSTRUCTOR_CONTRACT'
                    """, LocalDate.class, confirmed)).isEqualTo(start.minusDays(14));
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT due_date FROM edu.task WHERE run_id = ? AND task_type = 'RESULT_REPORT'
                    """, LocalDate.class, confirmed)).isEqualTo(end.plusDays(7));
            educationTasks.synchronize();
            assertThat(jdbcTemplate.queryForObject("SELECT sum(version) FROM edu.task WHERE run_id = ?",
                    Long.class, confirmed)).isZero();

            jdbcTemplate.update("""
                    UPDATE edu.task SET status = 'COMPLETED', version = 1
                    WHERE run_id = ? AND task_type = 'INSTRUCTOR_CONTRACT'
                    """, confirmed);
            jdbcTemplate.update("""
                    UPDATE edu.course_run SET start_date = start_date + 1, end_date = end_date + 1, owner_id = ?
                    WHERE id = ?
                    """, superAdminId, confirmed);
            educationTasks.synchronize();
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT due_date = ? AND owner_id = ? AND status = 'COMPLETED' AND version = 1
                    FROM edu.task WHERE run_id = ? AND task_type = 'INSTRUCTOR_CONTRACT'
                    """, Boolean.class, start.minusDays(14), adminId, confirmed)).isTrue();
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT due_date = ? AND owner_id = ? AND status = 'PLANNED' AND version = 1
                    FROM edu.task WHERE run_id = ? AND task_type = 'RESULT_REPORT'
                    """, Boolean.class, end.plusDays(8), superAdminId, confirmed)).isTrue();
            var admin = loginAs("admin.tester", "TestPass!2026#");
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            mockMvc.perform(get("/api/tasks").session(admin)
                            .param("keyword", "확정 자동 업무 교육"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(9));
            mockMvc.perform(get("/api/tasks").session(admin).param("runId", confirmed.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(9));
            mockMvc.perform(get("/api/tasks").session(admin).param("runId", tentative.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get("/api/tasks").session(viewer).param("runId", confirmed.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));

            String deadlines = "/api/course-runs/" + confirmed + "/contract-deadlines";
            String receipt = deadlines + "/PAYMENT_RECEIPT";
            String initial = "{\"dueDate\":\"2026-02-10\"}";
            mockMvc.perform(get(deadlines).session(viewer)).andExpect(status().isNotFound());
            mockMvc.perform(put(receipt).session(viewer).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(initial))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put(receipt).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(initial))
                    .andExpect(status().isNoContent());
            mockMvc.perform(put(receipt).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(initial))
                    .andExpect(status().isConflict());
            educationTasks.synchronize();
            mockMvc.perform(get("/api/tasks").session(admin).param("keyword", "PAYMENT_RECEIPT"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].dueDate").value("2026-02-10"));
            mockMvc.perform(get(deadlines).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.deadlines[0].version").value(0));
            var change = "{\"dueDate\":null,\"version\":0}";
            mockMvc.perform(put(receipt).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(change))
                    .andExpect(status().isNoContent());
            mockMvc.perform(put(receipt).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(change))
                    .andExpect(status().isConflict());
            mockMvc.perform(get(deadlines).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.deadlines[0].dueDate").doesNotExist());
            mockMvc.perform(put("/api/course-runs/" + cancelled + "/contract-deadlines/PAYMENT_RECEIPT")
                            .session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(initial))
                    .andExpect(status().isConflict());
        } finally {
            jdbcTemplate.update("DELETE FROM edu.task WHERE run_id IN (?, ?, ?)", confirmed, tentative, cancelled);
            jdbcTemplate.update("DELETE FROM edu.course_run WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    @Test
    void platformRenewalNoticesFollowSeoulDatesAndPreservePriorTerms() throws Exception {
        var today = kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate.today();
        var end = today.plusDays(6);
        int year = today.getYear();
        UUID org = UUID.randomUUID();
        UUID contract = UUID.randomUUID();
        UUID cancelled = UUID.randomUUID();
        UUID unknownDate = UUID.randomUUID();
        UUID outside = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (?) ON CONFLICT DO NOTHING", year);
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, '가상 갱신 기관')", org);
        jdbcTemplate.update("""
                INSERT INTO edu.platform_contract (id, organization_id, business_year, service_name, end_date, status, owner_id)
                VALUES (?, ?, ?, '가상 갱신 대상', ?, '확정', ?), (?, ?, ?, '가상 취소', ?, '취소', NULL),
                    (?, ?, ?, '가상 기간 미확인', NULL, '확정', NULL), (?, ?, ?, '가상 알림 기간 이전', ?, '확정', NULL)
                """, contract, org, year, end, adminId, cancelled, org, year, end,
                unknownDate, org, year, outside, org, year, today.plusDays(61));
        String role = "TEST_PLATFORM_NO_TASK";
        jdbcTemplate.update("INSERT INTO edu.role (code, name) VALUES (?, '가상 플랫폼 조회 역할')", role);
        jdbcTemplate.update("INSERT INTO edu.role_permission (role_code, resource, action) VALUES (?, 'PLATFORM_CONTRACT', 'READ')", role);
        UUID contractReader = createSeedUser("renewal.reader", "가상 플랫폼 조회", "TestPass!2026#", false, role);
        jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", contractReader, org);

        try {
            platformRenewals.generate(end.minusDays(61));
            assertThat(renewalThresholds(contract)).isEmpty();
            platformRenewals.generate(end.minusDays(60));
            assertThat(renewalThresholds(contract)).containsExactly(60);
            platformRenewals.generate(end.minusDays(31));
            assertThat(renewalThresholds(contract)).containsExactly(60);
            platformRenewals.generate(end.minusDays(30));
            assertThat(renewalThresholds(contract)).containsExactly(60, 30);

            var start = new CyclicBarrier(2);
            try (var workers = Executors.newFixedThreadPool(2)) {
                var first = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return platformRenewals.generate(today);
                });
                var second = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return platformRenewals.generate(today);
                });
                first.get(15, TimeUnit.SECONDS);
                second.get(15, TimeUnit.SECONDS);
            }
            assertThat(renewalThresholds(contract)).containsExactly(60, 30, 7);
            assertThat(renewalThresholds(cancelled)).isEmpty();
            assertThat(renewalThresholds(unknownDate)).isEmpty();
            assertThat(renewalThresholds(outside)).isEmpty();
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT owner_id FROM edu.task WHERE platform_contract_id = ? AND renewal_lead_days = 7
                    """, UUID.class, contract)).isEqualTo(adminId);

            var admin = loginAs("admin.tester", "TestPass!2026#");
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            var reader = loginAs("renewal.reader", "TestPass!2026#");
            String endpoint = "/api/platform-contracts";
            String keyword = "가상 갱신 대상";
            mockMvc.perform(get(endpoint).session(admin).param("keyword", keyword))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].renewalLeadDays").value(7))
                    .andExpect(jsonPath("$.rows[0].renewalDueDate").value(end.minusDays(7).toString()));
            mockMvc.perform(get(endpoint).session(viewer).param("keyword", keyword))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(0));
            mockMvc.perform(get(endpoint).session(reader).param("keyword", keyword))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.rows[0].renewalLeadDays").doesNotExist());

            String checklist = "/api/tasks";
            UUID taskId = jdbcTemplate.queryForObject("""
                    SELECT id FROM edu.task WHERE platform_contract_id = ? AND renewal_lead_days = 7
                    """, UUID.class, contract);
            mockMvc.perform(get(checklist).session(reader)).andExpect(status().isForbidden());
            mockMvc.perform(get(checklist).session(admin).param("keyword", keyword).param("mine", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(3));
            mockMvc.perform(get(checklist).session(viewer).param("keyword", keyword))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", viewerId, org);
            mockMvc.perform(get(checklist).session(viewer).param("keyword", keyword).param("overdue", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(3))
                    .andExpect(jsonPath("$.rows[2].id").value(taskId.toString()))
                    .andExpect(jsonPath("$.rows[2].overdue").value(true));
            String change = "{\"version\":0,\"status\":\"COMPLETED\"}";
            mockMvc.perform(patch(checklist + "/" + taskId).session(viewer).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(change))
                    .andExpect(status().isForbidden());
            mockMvc.perform(patch(checklist + "/" + taskId).session(admin).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(change))
                    .andExpect(status().isNoContent());
            mockMvc.perform(patch(checklist + "/" + taskId).session(admin).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(change))
                    .andExpect(status().isConflict());
            mockMvc.perform(get(checklist).session(viewer).param("keyword", keyword).param("overdue", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(2));

            jdbcTemplate.update("UPDATE edu.platform_contract SET owner_id = ? WHERE id = ?", viewerId, contract);
            new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
                jdbcTemplate.execute("SET LOCAL ROLE edu_app");
                platformRenewals.generate(today);
                platformRenewals.generate(today);
            });
            mockMvc.perform(get(checklist).session(viewer).param("keyword", keyword).param("sort", "dueDate,asc"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(3))
                    .andExpect(jsonPath("$.rows[0].renewalLeadDays").value(60))
                    .andExpect(jsonPath("$.rows[0].owner").value("조회테스터"))
                    .andExpect(jsonPath("$.rows[0].version").value(1))
                    .andExpect(jsonPath("$.rows[1].renewalLeadDays").value(30))
                    .andExpect(jsonPath("$.rows[1].owner").value("조회테스터"))
                    .andExpect(jsonPath("$.rows[1].version").value(1))
                    .andExpect(jsonPath("$.rows[2].id").value(taskId.toString()))
                    .andExpect(jsonPath("$.rows[2].status").value("COMPLETED"))
                    .andExpect(jsonPath("$.rows[2].version").value(1));
            mockMvc.perform(get(checklist).session(viewer).param("keyword", keyword).param("mine", "true")
                            .param("overdue", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(2))
                    .andExpect(jsonPath("$.rows[0].renewalLeadDays").value(60))
                    .andExpect(jsonPath("$.rows[1].renewalLeadDays").value(30));
            mockMvc.perform(get(checklist).session(admin).param("keyword", keyword).param("mine", "true"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows[0].id").value(taskId.toString()));
            assertThat(jdbcTemplate.queryForObject("SELECT owner_id FROM edu.task WHERE id = ?",
                    UUID.class, taskId)).isEqualTo(adminId);

            jdbcTemplate.update("UPDATE edu.platform_contract SET end_date = ? WHERE id = ?", today.plusDays(20), contract);
            mockMvc.perform(get(checklist).session(admin).param("keyword", keyword))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get(endpoint).session(admin).param("keyword", keyword))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].renewalLeadDays").doesNotExist());
            platformRenewals.generate(today);
            assertThat(renewalThresholds(contract)).containsExactly(60, 60, 30, 30, 7);
            mockMvc.perform(get(checklist).session(viewer).param("keyword", keyword))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(2))
                    .andExpect(jsonPath("$.rows[0].owner").value("조회테스터"))
                    .andExpect(jsonPath("$.rows[1].owner").value("조회테스터"));
            mockMvc.perform(get(endpoint).session(admin).param("keyword", keyword))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].renewalLeadDays").value(30));
        } finally {
            jdbcTemplate.update("DELETE FROM edu.task WHERE platform_contract_id IN (?, ?, ?, ?)", contract, cancelled, unknownDate, outside);
            jdbcTemplate.update("DELETE FROM edu.platform_contract WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.user_role WHERE user_id = ?", contractReader);
            jdbcTemplate.update("DELETE FROM edu.role_permission WHERE role_code = ?", role);
            jdbcTemplate.update("DELETE FROM edu.role WHERE code = ?", role);
        }
    }

    private List<Integer> renewalThresholds(UUID contractId) {
        return jdbcTemplate.queryForList("""
                SELECT renewal_lead_days FROM edu.task WHERE platform_contract_id = ? ORDER BY renewal_lead_days DESC
                """, Integer.class, contractId);
    }

    @Test
    void platformContractWritesRespectScopeFinanceAndVersion() throws Exception {
        UUID org = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        UUID product = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?), (?, ?)",
                org, "가상 계약 기관 A", other, "가상 계약 기관 B");
        jdbcTemplate.update("INSERT INTO edu.platform_product (id, name, active) VALUES (?, '가상 플랫폼 상품', true)", product);
        UUID staffId = createSeedUser("platform.staff", "가상 담당자", "TestPass!2026#", false, "STAFF");
        jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", staffId, org);

        try {
            String endpoint = "/api/platform-contracts";
            String base = """
                    {"organizationId":"%s","businessYear":2026,"productId":"%s","serviceName":"가상 서비스",
                     "startDate":"2026-12-01","endDate":"2027-01-31","ownerId":"%s","reportStatus":"예정"}
                    """.formatted(org, product, staffId).strip();
            String finance = base.substring(0, base.length() - 1) + """
                    ,"finance":{"revenue":"999999999999999999","settlementStatus":"대기","invoiceStatus":"미발행"}}
                    """;
            var admin = loginAs("admin.tester", "TestPass!2026#");
            var staff = loginAs("platform.staff", "TestPass!2026#");
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            mockMvc.perform(get(endpoint + "/options").session(viewer)).andExpect(status().isForbidden());
            mockMvc.perform(get(endpoint + "/options/owners").session(staff).param("organizationId", other.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            mockMvc.perform(post(endpoint).session(staff).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON).content(finance)).andExpect(status().isForbidden());
            mockMvc.perform(post(endpoint).session(staff).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON).content(base.replace(org.toString(), other.toString())))
                    .andExpect(status().isUnprocessableEntity());
            mockMvc.perform(post(endpoint).session(admin).with(csrf()).header("Idempotency-Key", UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON).content(base.replace("2027-01-31", "2026-11-30")))
                    .andExpect(status().isUnprocessableEntity());

            UUID key = UUID.randomUUID();
            var registered = mockMvc.perform(post(endpoint).session(admin).with(csrf()).header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON).content(finance)).andExpect(status().isCreated()).andReturn();
            String id = objectMapper.readTree(registered.getResponse().getContentAsString()).get("id").asString();
            mockMvc.perform(post(endpoint).session(admin).with(csrf()).header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON).content(finance)).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(id));
            mockMvc.perform(post(endpoint).session(admin).with(csrf()).header("Idempotency-Key", key)
                    .contentType(MediaType.APPLICATION_JSON).content(finance.replace("가상 서비스", "다른 서비스")))
                    .andExpect(status().isConflict());

            String detail = endpoint + "/" + id;
            jdbcTemplate.update("UPDATE edu.platform_contract SET original_period = ? WHERE id = ?", "가상 원본 기간", UUID.fromString(id));
            mockMvc.perform(get(detail).session(viewer)).andExpect(status().isNotFound());
            mockMvc.perform(get(detail).session(staff)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.revenue").doesNotExist()).andExpect(jsonPath("$.version").value(0));

            String updated = "{\"version\":0,\"contract\":" + base.replace("2027-01-31", "2027-02-01") + "}";
            mockMvc.perform(patch(detail).session(staff).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(updated))
                    .andExpect(status().isNoContent());
            mockMvc.perform(patch(detail).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(updated))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PLATFORM_CONTRACT_STALE"));
            mockMvc.perform(get(detail).session(admin)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.endDate").value("2027-02-01")).andExpect(jsonPath("$.version").value(1))
                    .andExpect(jsonPath("$.revenue").value("999999999999999999"))
                    .andExpect(jsonPath("$.invoiceStatus").value("미발행"));
            String simultaneous = updated.replace("\"version\":0", "\"version\":1");
            var start = new CyclicBarrier(2);
            try (var workers = Executors.newFixedThreadPool(2)) {
                var first = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mockMvc.perform(patch(detail).session(admin).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(simultaneous)).andReturn().getResponse().getStatus();
                });
                var second = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mockMvc.perform(patch(detail).session(staff).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content(simultaneous)).andReturn().getResponse().getStatus();
                });
                assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                        .containsExactlyInAnyOrder(204, 409);
            }
            mockMvc.perform(get(endpoint).session(admin).param("keyword", "가상 서비스"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.rows[0].revenueExact").value("999999999999999999"));
            assertThat(jdbcTemplate.queryForObject("SELECT original_period FROM edu.platform_contract WHERE id = ?",
                    String.class, UUID.fromString(id))).isEqualTo("가상 원본 기간");
        } finally {
            jdbcTemplate.update("DELETE FROM edu.platform_contract WHERE organization_id IN (?, ?)", org, other);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE user_id = ?", staffId);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id IN (?, ?)", org, other);
            jdbcTemplate.update("DELETE FROM edu.platform_product WHERE id = ?", product);
        }
    }

    @Test
    void bookPaymentAllocationProtectsBothBalancesUnderConcurrentRequests() throws Exception {
        UUID org = UUID.randomUUID();
        var orders = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()).stream().sorted().toList();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?)", org, "가상 묶음 결제 기관");
        for (UUID order : orders) {
            jdbcTemplate.update("""
                    INSERT INTO edu.book_order (id, organization_id, business_year, status)
                    VALUES (?, ?, 2026, 'CONFIRMED')
                    """, order, org);
            jdbcTemplate.update("""
                    INSERT INTO edu.book_order_item (order_id, title_snapshot, quantity, unit_price)
                    VALUES (?, '가상 결제 도서', 1, 100)
                    """, order);
        }
        UUID firstOrder = orders.getFirst();
        String create = "/api/book-payments";
        String history = "/api/book-orders/" + firstOrder + "/payments";

        try {
            var admin = loginAs("admin.tester", "TestPass!2026#");
            var otherSession = loginAs("admin.tester", "TestPass!2026#");
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            mockMvc.perform(get(history).session(viewer)).andExpect(status().isForbidden());

            String invalid = paymentBody(200, allocation(firstOrder, 1) + "," + allocation(orders.get(1), 101));
            assertThat(postBookPayment(create, admin, UUID.randomUUID(), invalid).getResponse().getStatus()).isEqualTo(409);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM edu.book_payment WHERE organization_id = ?", Integer.class, org)).isZero();
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM edu.payable WHERE book_order_id = ?", Integer.class, firstOrder)).isZero();

            UUID creationKey = UUID.randomUUID();
            String initial = paymentBody(150, allocation(firstOrder, 50));
            var created = postBookPayment(create, admin, creationKey, initial);
            assertThat(created.getResponse().getStatus()).isEqualTo(201);
            String paymentId = objectMapper.readTree(created.getResponse().getContentAsString()).get("paymentId").asString();
            var replay = postBookPayment(create, admin, creationKey, initial);
            assertThat(replay.getResponse().getContentAsString()).isEqualTo(created.getResponse().getContentAsString());
            assertThat(postBookPayment(create, admin, creationKey, paymentBody(151, allocation(firstOrder, 50)))
                    .getResponse().getStatus()).isEqualTo(409);

            String append = "/api/payments/" + paymentId + "/allocations";
            assertConcurrentPaymentStatuses(append, admin, otherSession,
                    "{\"allocations\":[" + allocation(orders.get(1), 70) + "]}",
                    "{\"allocations\":[" + allocation(orders.get(2), 70) + "]}");
            assertConcurrentPaymentStatuses(create, admin, otherSession,
                    paymentBody(40, allocation(firstOrder, 40)), paymentBody(40, allocation(firstOrder, 40)));
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT count(*) = 3 AND sum(a.amount) = 160
                        AND sum(a.amount) FILTER (WHERE a.payment_id = ?) = 120
                        AND sum(a.amount) FILTER (WHERE d.book_order_id = ?) = 90
                    FROM edu.payment_allocation a JOIN edu.payable d ON d.id = a.payable_id
                    JOIN edu.book_payment b ON b.payment_id = a.payment_id WHERE b.organization_id = ?
                    """, Boolean.class, UUID.fromString(paymentId), firstOrder, org)).isTrue();

            var historyResponse = mockMvc.perform(get(history).session(admin))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.entries.length()").value(2)).andReturn();
            var entries = objectMapper.readTree(historyResponse.getResponse().getContentAsString()).get("entries");
            var original = paymentId.equals(entries.get(0).get("id").asString()) ? entries.get(0) : entries.get(1);
            assertThat(original.get("id").asString()).isEqualTo(paymentId);
            assertThat(original.get("remaining").asString()).isEqualTo("30");

            String reversal = "/api/book-payments/" + paymentId + "/reversals";
            String invalidCorrection = "{\"reason\":\"가상 정정\",\"replacement\":"
                    + paymentBody(61, allocation(firstOrder, 61)) + "}";
            assertThat(postBookPayment(reversal, admin, UUID.randomUUID(), invalidCorrection).getResponse().getStatus())
                    .isEqualTo(409);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM edu.payment WHERE reversed_payment_id = ?",
                    Integer.class, UUID.fromString(paymentId))).isZero();

            UUID correctionKey = UUID.randomUUID();
            String correction = "{\"reason\":\"배분액 정정\",\"replacement\":"
                    + paymentBody(60, allocation(firstOrder, 60)) + "}";
            var correctionStart = new CyclicBarrier(2);
            try (var workers = Executors.newFixedThreadPool(2)) {
                var firstCorrection = workers.submit(() -> {
                    correctionStart.await(10, TimeUnit.SECONDS);
                    return postBookPayment(reversal, admin, correctionKey, correction).getResponse().getStatus();
                });
                var secondCorrection = workers.submit(() -> {
                    correctionStart.await(10, TimeUnit.SECONDS);
                    return postBookPayment(reversal, otherSession, correctionKey, correction).getResponse().getStatus();
                });
                assertThat(List.of(firstCorrection.get(15, TimeUnit.SECONDS), secondCorrection.get(15, TimeUnit.SECONDS)))
                        .containsExactly(201, 201);
            }
            assertThat(postBookPayment(reversal, admin, UUID.randomUUID(), correction).getResponse().getStatus()).isEqualTo(409);
            var correctedResponse = mockMvc.perform(get(history).session(admin))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.entries.length()").value(3)).andReturn();
            var correctedEntries = objectMapper.readTree(correctedResponse.getResponse().getContentAsString()).get("entries");
            String replacementId = null;
            for (int i = 0; i < correctedEntries.size(); i++) {
                var entry = correctedEntries.get(i);
                if (paymentId.equals(entry.get("id").asString())) {
                    assertThat(entry.get("allocatable").asBoolean()).isFalse();
                    assertThat(entry.get("reversalReason").asString()).isEqualTo("배분액 정정");
                    assertThat(entry.get("allocated").asString()).isEqualTo("50");
                    replacementId = entry.get("replacementPaymentId").asString();
                }
            }
            assertThat(replacementId).isNotBlank();
            assertThat(postBookPayment("/api/book-payments/" + replacementId + "/reversals", admin, UUID.randomUUID(),
                    "{\"reason\":\"가상 결제 취소\"}").getResponse().getStatus()).isEqualTo(201);
            assertThat(postBookPayment(create, admin, UUID.randomUUID(), paymentBody(60, allocation(firstOrder, 60)))
                    .getResponse().getStatus()).isEqualTo(201);
            assertThat(jdbcTemplate.queryForObject("""
                    SELECT count(*) = 2 AND sum(a.amount) = 100 AND bool_and(d.book_order_id = ?)
                    FROM edu.payment_allocation a JOIN edu.payable d ON d.id = a.payable_id
                    JOIN edu.book_payment b ON b.payment_id = a.payment_id
                    WHERE b.organization_id = ? AND NOT EXISTS (
                        SELECT 1 FROM edu.payment r WHERE r.reversed_payment_id = a.payment_id AND r.status = 'CONFIRMED')
                    """, Boolean.class, firstOrder, org)).isTrue();
            assertThat(postBookPayment(create, admin, UUID.randomUUID(), paymentBody(1, allocation(firstOrder, 1)))
                    .getResponse().getStatus()).isEqualTo(409);
            mockMvc.perform(get("/api/book-orders").session(admin).param("keyword", "가상 묶음 결제 기관"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totals.netBookCost").value("300"));
        } finally {
            var reversals = jdbcTemplate.queryForList("""
                    DELETE FROM edu.book_payment_reversal WHERE original_payment_id IN (
                        SELECT payment_id FROM edu.book_payment WHERE organization_id = ?
                    ) RETURNING reversal_payment_id
                    """, UUID.class, org);
            for (UUID reversalId : reversals) {
                jdbcTemplate.update("DELETE FROM edu.payment WHERE id = ?", reversalId);
            }
            jdbcTemplate.update("""
                    DELETE FROM edu.payment_allocation WHERE payment_id IN (
                        SELECT payment_id FROM edu.book_payment WHERE organization_id = ?
                    )
                    """, org);
            jdbcTemplate.update("""
                    DELETE FROM edu.book_payment_request WHERE payment_id IN (
                        SELECT payment_id FROM edu.book_payment WHERE organization_id = ?
                    )
                    """, org);
            jdbcTemplate.update("""
                    WITH removed AS (DELETE FROM edu.book_payment WHERE organization_id = ? RETURNING payment_id)
                    DELETE FROM edu.payment WHERE id IN (SELECT payment_id FROM removed)
                    """, org);
            jdbcTemplate.update("DELETE FROM edu.payable WHERE book_order_id IN (SELECT id FROM edu.book_order WHERE organization_id = ?)", org);
            jdbcTemplate.update("DELETE FROM edu.book_order_item WHERE order_id IN (SELECT id FROM edu.book_order WHERE organization_id = ?)", org);
            jdbcTemplate.update("DELETE FROM edu.book_order WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    private void assertConcurrentPaymentStatuses(String endpoint, MockHttpSession firstSession, MockHttpSession secondSession,
            String firstBody, String secondBody) throws Exception {
        racePayments(endpoint, firstSession, secondSession, firstBody, secondBody, UUID.randomUUID(), UUID.randomUUID(), 201);
    }

    private UUID racePayments(String endpoint, MockHttpSession firstSession, MockHttpSession secondSession,
            String firstBody, String secondBody, UUID firstKey, UUID secondKey, int successStatus) throws Exception {
        var start = new CyclicBarrier(2);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return postBookPayment(endpoint, firstSession, firstKey, firstBody).getResponse().getStatus();
            });
            var second = workers.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return postBookPayment(endpoint, secondSession, secondKey, secondBody).getResponse().getStatus();
            });
            int firstStatus = first.get(15, TimeUnit.SECONDS);
            assertThat(List.of(firstStatus, second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(successStatus, 409);
            return firstStatus == successStatus ? firstKey : secondKey;
        }
    }

    private MvcResult postBookPayment(String endpoint, MockHttpSession session, UUID key, String body) throws Exception {
        return mockMvc.perform(post(endpoint).session(session).with(csrf()).header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private static String allocation(UUID order, int amount) {
        return "{\"orderId\":\"%s\",\"amount\":\"%d\"}".formatted(order, amount);
    }

    private static String paymentBody(int amount, String allocations) {
        return "{\"amount\":\"%d\",\"paidAt\":\"2026-12-08T12:00+09:00\",\"allocations\":[%s]}"
                .formatted(amount, allocations);
    }

    @Test
    void netBookCostUsesAllMatchingRowsAndCountsOrderShippingOnce() throws Exception {
        UUID org = UUID.randomUUID();
        UUID run = UUID.randomUUID();
        UUID confirmed = UUID.randomUUID();
        UUID draft = UUID.randomUUID();
        UUID item = UUID.randomUUID();
        UUID secondItem = UUID.randomUUID();
        UUID draftItem = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?)", org, "가상 순교재비 기관");
        jdbcTemplate.update("""
                INSERT INTO edu.book_order (id, organization_id, business_year, status, shipping_fee, order_date)
                VALUES (?, ?, 2026, 'CONFIRMED', 300, DATE '2025-12-31'),
                    (?, ?, 2026, 'DRAFT', 900, DATE '2025-12-31')
                """, confirmed, org, draft, org);
        jdbcTemplate.update("""
                INSERT INTO edu.book_order_item (id, order_id, title_snapshot, quantity, unit_price)
                VALUES (?, ?, '가상 순교재비 도서 A', 3, 1000), (?, ?, '가상 순교재비 도서 B', 1, 2000),
                    (?, ?, '가상 순교재비 도서 A', 1, 9000)
                """, item, confirmed, secondItem, confirmed, draftItem, draft);
        jdbcTemplate.update("""
                INSERT INTO edu.return_item (item_id, quantity, refund_amount, return_fee, status)
                VALUES (?, 1, 700, 30, 'CONFIRMED'), (?, 1, 500, NULL, 'CONFIRMED'),
                    (?, 1, 800, 80, 'PENDING'), (?, 1, 900, 90, 'CANCELLED')
                """, item, item, item, secondItem);

        try {
            String endpoint = "/api/book-orders";
            String keyword = "가상 순교재비";
            var admin = loginAs("admin.tester", "TestPass!2026#");
            mockMvc.perform(get(endpoint).session(admin).param("keyword", keyword).param("year", "2026")
                            .param("orderYear", "2025").param("page", "2").param("size", "1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.totalCount").value(3))
                    .andExpect(jsonPath("$.totals.netBookCost").value("4130"));
            mockMvc.perform(get(endpoint).session(admin).param("organizationId", org.toString()).param("size", "1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(3))
                    .andExpect(jsonPath("$.totals.netBookCost").value("4130"));
            mockMvc.perform(get(endpoint).session(admin).param("organizationId", UUID.randomUUID().toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0));
            mockMvc.perform(get(endpoint).session(admin).param("keyword", keyword + " 도서 A"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totals.netBookCost").value("2130"));
            mockMvc.perform(get(endpoint).session(admin).param("keyword", keyword).param("orderYear", "2026"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totals.netBookCost").value("0"));

            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", viewerId, org);
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            mockMvc.perform(get(endpoint).session(viewer).param("keyword", keyword))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(3))
                    .andExpect(jsonPath("$.totals.netBookCost").doesNotExist());
            String dashboard = "/api/dashboard/book-cost";
            mockMvc.perform(get(dashboard).session(viewer)).andExpect(status().isForbidden());

            jdbcTemplate.update("INSERT INTO edu.user_role (user_id, role_code) VALUES (?, 'FINANCE')", viewerId);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE user_id = ?", viewerId);
            var finance = loginAs("viewer.tester", "TestPass!2026#");
            mockMvc.perform(get(endpoint).session(finance).param("organizationId", org.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(0))
                    .andExpect(jsonPath("$.totals.netBookCost").value("0"));
            mockMvc.perform(get(endpoint).session(finance).param("keyword", keyword))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totals.netBookCost").value("0"));
            mockMvc.perform(get(dashboard).session(finance).param("year", "2026"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.netBookCost").doesNotExist());
            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", viewerId, org);
            mockMvc.perform(get(dashboard).session(finance).param("year", "2026").param("season", "UNCLASSIFIED"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.netBookCost").value("4130"))
                    .andExpect(jsonPath("$.unclassifiedOrderCount").value(1));
            jdbcTemplate.update("""
                    INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                    VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1) ON CONFLICT DO NOTHING
                    """);
            jdbcTemplate.update("""
                    INSERT INTO edu.course_run (id, organization_id, course_name, business_year, season_code, planned_book_cost)
                    VALUES (?, ?, '가상 교재 연결 교육', 2026, 'WINTER', 10000)
                    """, run, org);
            jdbcTemplate.update("UPDATE edu.book_order SET run_id = ? WHERE id = ?", run, confirmed);
            mockMvc.perform(get(dashboard).session(finance).param("year", "2026").param("season", "WINTER"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.netBookCost").value("4130"))
                    .andExpect(jsonPath("$.unclassifiedOrderCount").value(0))
                    .andExpect(jsonPath("$.missingItemsOrderCount").value(0));
            mockMvc.perform(get(dashboard).session(finance).param("year", "2026").param("season", "UNCLASSIFIED"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.netBookCost").doesNotExist());
        } finally {
            jdbcTemplate.update("DELETE FROM edu.return_item WHERE item_id IN (?, ?)", item, secondItem);
            jdbcTemplate.update("DELETE FROM edu.book_order_item WHERE order_id IN (?, ?)", confirmed, draft);
            jdbcTemplate.update("DELETE FROM edu.book_order WHERE id IN (?, ?)", confirmed, draft);
            jdbcTemplate.update("DELETE FROM edu.course_run WHERE id = ?", run);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    @Test
    void bookReturnsKeepQuantityAndFinanceScopeUnderConcurrentRegistration() throws Exception {
        UUID org = UUID.randomUUID();
        UUID order = UUID.randomUUID();
        UUID item = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?)", org, "가상 반품 기관");
        jdbcTemplate.update("""
                INSERT INTO edu.book_order (id, organization_id, business_year, status)
                VALUES (?, ?, 2026, 'CONFIRMED')
                """, order, org);
        jdbcTemplate.update("""
                INSERT INTO edu.book_order_item (id, order_id, title_snapshot, quantity, unit_price)
                VALUES (?, ?, '가상 반품 도서', 3, 1000)
                """, item, order);
        String endpoint = "/api/book-orders/" + order + "/returns";
        String body = """
                {"itemId":"%s","quantity":2,"refundAmount":"999999999999999999","returnFee":"0"}
                """.formatted(item);

        try {
            var viewer = loginAs("viewer.tester", "TestPass!2026#");
            mockMvc.perform(get(endpoint).session(viewer)).andExpect(status().isNotFound());
            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)", viewerId, org);
            mockMvc.perform(post(endpoint).session(viewer).with(csrf())
                    .header("Idempotency-Key", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());

            var admin = loginAs("admin.tester", "TestPass!2026#");
            var secondAdmin = loginAs("admin.tester", "TestPass!2026#");
            UUID firstKey = UUID.randomUUID();
            UUID secondKey = UUID.randomUUID();
            UUID winningKey;
            var start = new CyclicBarrier(2);
            try (var workers = Executors.newFixedThreadPool(2)) {
                var first = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return registerBookReturn(endpoint, admin, firstKey, body).getResponse().getStatus();
                });
                var second = workers.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return registerBookReturn(endpoint, secondAdmin, secondKey, body).getResponse().getStatus();
                });
                int firstStatus = first.get(15, TimeUnit.SECONDS);
                int secondStatus = second.get(15, TimeUnit.SECONDS);
                assertThat(List.of(firstStatus, secondStatus)).containsExactlyInAnyOrder(201, 409);
                winningKey = firstStatus == 201 ? firstKey : secondKey;
            }

            var replay = registerBookReturn(endpoint, admin, winningKey, body);
            assertThat(replay.getResponse().getStatus()).isEqualTo(201);
            assertThat(objectMapper.readTree(replay.getResponse().getContentAsString()).get("refundAmount").asString())
                    .isEqualTo("999999999999999999");
            mockMvc.perform(get(endpoint).session(viewer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].quantity").value(2))
                    .andExpect(jsonPath("$[0].refundAmount").doesNotExist())
                    .andExpect(jsonPath("$[0].returnFee").doesNotExist());
        } finally {
            jdbcTemplate.update("DELETE FROM edu.return_item WHERE item_id = ?", item);
            jdbcTemplate.update("DELETE FROM edu.book_order_item WHERE id = ?", item);
            jdbcTemplate.update("DELETE FROM edu.book_order WHERE id = ?", order);
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", org);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id = ?", org);
        }
    }

    private MvcResult registerBookReturn(String endpoint, MockHttpSession session, UUID key, String body) throws Exception {
        return mockMvc.perform(post(endpoint).session(session).with(csrf())
                .header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    @Test
    void aliasChangesRespectOrganizationScopeAndRollBackOnConflict() throws Exception {
        UUID id = UUID.randomUUID();
        UUID otherId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?), (?, ?)",
                id, "가상 별칭 기관", otherId, "가상 별칭 기관 B");
        try {
            jdbcTemplate.update("INSERT INTO edu.organization_alias (organization_id, alias) VALUES (?, ?), (?, ?)",
                    id, "기존 가상 별칭", otherId, "다른 기관의 가상 별칭");
            String endpoint = "/api/organizations/" + id + "/aliases";
            MockHttpSession viewer = loginAs("viewer.tester", "TestPass!2026#");
            MockHttpSession admin = loginAs("admin.tester", "TestPass!2026#");
            mockMvc.perform(get(endpoint).session(viewer))
                    .andExpect(status().isNotFound());
            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)",
                    viewerId, id);
            mockMvc.perform(get(endpoint).session(viewer))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.aliases[0]").value("기존 가상 별칭"));
            mockMvc.perform(patch(endpoint).session(viewer).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"version\":0,\"aliases\":[]}"))
                    .andExpect(status().isForbidden());

            mockMvc.perform(patch(endpoint).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"version\":0,\"aliases\":[\"새 가상 별칭\",\"다른 기관의 가상 별칭\"]}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORGANIZATION_ALIAS_CONFLICT"));
            mockMvc.perform(get(endpoint).session(admin))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(0))
                    .andExpect(jsonPath("$.aliases.length()").value(1))
                    .andExpect(jsonPath("$.aliases[0]").value("기존 가상 별칭"));

            mockMvc.perform(patch(endpoint).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"version\":0,\"aliases\":[\" 새 가상 별칭 \"]}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.version").value(1))
                    .andExpect(jsonPath("$.aliases[0]").value("새 가상 별칭"));
            mockMvc.perform(patch(endpoint).session(admin).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"version\":0,\"aliases\":[]}"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("ORGANIZATION_UPDATE_CONFLICT"));
            mockMvc.perform(get("/api/organizations").session(viewer).param("keyword", "새 가상 별칭"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1));
        } finally {
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", id);
            jdbcTemplate.update("DELETE FROM edu.organization_alias WHERE organization_id IN (?, ?)", id, otherId);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id IN (?, ?)", id, otherId);
        }
    }

    @Test
    void organizationWritesRequirePermissionAndProtectRetriesAndVersions() throws Exception {
        String endpoint = "/api/organizations";
        String key = UUID.randomUUID().toString();
        String body = "{\"name\":\"가상 등록 기관\"}";
        MockHttpSession viewer = loginAs("viewer.tester", "TestPass!2026#");
        MockHttpSession admin = loginAs("admin.tester", "TestPass!2026#");

        mockMvc.perform(post(endpoint).session(viewer).with(csrf()).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(endpoint).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());

        MvcResult created = mockMvc.perform(post(endpoint).session(admin).with(csrf()).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(0))
                .andReturn();
        String id = objectMapper.readTree(created.getResponse().getContentAsByteArray()).path("id").asText();
        String update = "{\"name\":\"가상 수정 기관\",\"active\":false,\"version\":0}";

        mockMvc.perform(patch(endpoint + "/" + id).session(viewer).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch(endpoint + "/" + id).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.version").value(1));
        mockMvc.perform(patch(endpoint + "/" + id).session(admin).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(update))
                .andExpect(status().isConflict());

        mockMvc.perform(post(endpoint).session(admin).with(csrf()).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.version").value(0));
        mockMvc.perform(post(endpoint).session(admin).with(csrf()).header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"다른 가상 기관\"}"))
                .andExpect(status().isConflict());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM edu.audit_event WHERE target_id = ? AND action IN ('ORGANIZATION_CREATE', 'ORGANIZATION_UPDATE')",
                Long.class, id)).isEqualTo(2L);
    }

    @Test
    void organizationSearchUsesTheSameScopeForRowsAndCounts() throws Exception {
        UUID visibleId = UUID.randomUUID();
        UUID hiddenId = UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO edu.organization (id, name) VALUES (?, ?), (?, ?)",
                visibleId, "가상 기관 A", hiddenId, "가상 기관 B");
        try {
            jdbcTemplate.update("INSERT INTO edu.organization_alias (alias, organization_id) VALUES (?, ?), (?, ?)",
                    "가상%검색 A", visibleId, "가상%검색 B", hiddenId);
            mockMvc.perform(get("/api/organizations"))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(get("/api/organizations").session(loginAs("auditor.tester", "TestPass!2026#")))
                    .andExpect(status().isForbidden());

            MockHttpSession session = loginAs("viewer.tester", "TestPass!2026#");
            mockMvc.perform(get("/api/organizations").session(session).param("keyword", "%검색"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(0));
            jdbcTemplate.update("INSERT INTO edu.employee_scope (user_id, organization_id) VALUES (?, ?)",
                    viewerId, visibleId);

            mockMvc.perform(get("/api/organizations").session(session).param("keyword", "%검색").param("active", "true"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.size").value(20))
                    .andExpect(jsonPath("$.rows.length()").value(1))
                    .andExpect(jsonPath("$.rows[0].id").value(visibleId.toString()));
            mockMvc.perform(get("/api/organizations").session(session).param("page", "2"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(1))
                    .andExpect(jsonPath("$.rows.length()").value(0));
            mockMvc.perform(get("/api/organizations").session(loginAs("admin.tester", "TestPass!2026#"))
                            .param("keyword", "%검색").param("sort", "name,desc"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalCount").value(2))
                    .andExpect(jsonPath("$.rows[0].id").value(hiddenId.toString()));
        } finally {
            jdbcTemplate.update("DELETE FROM edu.employee_scope WHERE organization_id = ?", visibleId);
            jdbcTemplate.update("DELETE FROM edu.organization_alias WHERE organization_id IN (?, ?)", visibleId, hiddenId);
            jdbcTemplate.update("DELETE FROM edu.organization WHERE id IN (?, ?)", visibleId, hiddenId);
        }
    }

    @Test
    void unauthenticatedRequestsReturn401() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get("/api/admin/users"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginRequiresCsrfAndRotatesSessionAndForcesInitialPasswordChange() throws Exception {
        createSeedUser("first.staff", "신규직원", "TempInit!2026", true, "STAFF");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"first.staff\",\"password\":\"TempInit!2026\"}"))
                .andExpect(status().isForbidden());

        MockHttpSession session = loginAs("first.staff", "TempInit!2026");

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(true))
                .andExpect(header().string("Cache-Control", "no-store, no-cache, must-revalidate"));

        mockMvc.perform(get("/api/preferences/course-runs").session(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

        mockMvc.perform(post("/api/auth/change-password")
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"TempInit!2026\",\"newPassword\":\"NewStrong!2026\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(false));

        mockMvc.perform(get("/api/preferences/course-runs").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pageSize").value(20));
    }

    @Test
    void locksAccountAfterFiveFailedAttempts() throws Exception {
        createSeedUser("lockout.tester", "잠금테스터", "TestPass!2026#", false, "VIEWER");
        for (int i = 0; i < 4; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"loginId\":\"lockout.tester\",\"password\":\"WrongPass!2026\"}"))
                    .andExpect(status().isUnauthorized());
        }
        mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"lockout.tester\",\"password\":\"WrongPass!2026\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"lockout.tester\",\"password\":\"TestPass!2026#\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
    }

    @Test
    void enforcesRbacAndSuperAdminProtectionsAndSessionInvalidation() throws Exception {
        MockHttpSession viewerSession = loginAs("viewer.tester", "TestPass!2026#");
        mockMvc.perform(get("/api/admin/users").session(viewerSession))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/audit").session(viewerSession))
                .andExpect(status().isForbidden());

        MockHttpSession adminSession = loginAs("admin.tester", "TestPass!2026#");
        // ADMIN cannot create a SUPER_ADMIN
        mockMvc.perform(post("/api/admin/users")
                        .session(adminSession)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"escalate\",\"displayName\":\"권한상승\",\"initialPassword\":\"Escalated!2026\",\"roles\":[\"SUPER_ADMIN\"]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUPER_ADMIN_MANAGE_FORBIDDEN"));

        // ADMIN cannot deactivate a SUPER_ADMIN
        mockMvc.perform(post("/api/admin/users/" + superAdminId + "/deactivate")
                        .session(adminSession)
                        .with(csrf()))
                .andExpect(status().isForbidden());

        // ADMIN can create a STAFF user
        MvcResult created = mockMvc.perform(post("/api/admin/users")
                        .session(adminSession)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"new.staff\",\"displayName\":\"운영신규\",\"initialPassword\":\"StaffInit!2026\",\"roles\":[\"STAFF\"]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mustChangePassword").value(true))
                .andReturn();
        JsonNode createdJson = objectMapper.readTree(created.getResponse().getContentAsString());
        String newStaffId = createdJson.get("id").asText();

        // SUPER_ADMIN does NOT get PAYEE_SECURE:REVEAL automatically
        MockHttpSession superSession = loginAs("super.tester", "TestPass!2026#");
        MvcResult meResult = mockMvc.perform(get("/api/auth/me").session(superSession))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(meResult.getResponse().getContentAsString()).doesNotContain("PAYEE_SECURE:REVEAL");

        // Last active SUPER_ADMIN cannot be deactivated
        mockMvc.perform(post("/api/admin/users/" + superAdminId + "/deactivate")
                        .session(superSession)
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LAST_SUPER_ADMIN_PROTECTED"));

        // SUPER_ADMIN cannot strip essential admin role management permission from SUPER_ADMIN
        mockMvc.perform(put("/api/admin/roles/SUPER_ADMIN/permissions")
                        .session(superSession)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"permissions\":[\"DASHBOARD:READ\"]}"))
                .andExpect(status().isUnprocessableEntity());

        // Role change invalidates target user's active session via auth_version
        mockMvc.perform(patch("/api/admin/users/" + viewerId)
                        .session(superSession)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"STAFF\"]}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/auth/me").session(viewerSession))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALIDATED"));

        // Verify staff user exists in search
        mockMvc.perform(get("/api/admin/users?keyword=new.staff").session(superSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(1))
                .andExpect(jsonPath("$.rows[0].id").value(newStaffId));
    }

    @Test
    void auditorCanViewAndExportAuditAndPreferencesStripUnauthorizedFinanceColumns() throws Exception {
        MockHttpSession auditorSession = loginAs("auditor.tester", "TestPass!2026#");
        mockMvc.perform(get("/api/admin/audit").session(auditorSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows").isArray());

        mockMvc.perform(get("/api/admin/audit/export").session(auditorSession))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv; charset=UTF-8"));

        jdbcTemplate.update("""
                INSERT INTO edu.audit_event (action, outcome, request_id, target_id, occurred_at)
                SELECT 'GRID_EXPORT', 'SUCCESS', 'grid-' || n, '=test',
                       TIMESTAMPTZ '2026-01-01 00:00:00+09' + n * INTERVAL '1 second'
                FROM generate_series(1,10001) n
                """);
        jdbcTemplate.update("""
                INSERT INTO edu.audit_event (action, outcome, request_id, occurred_at) VALUES
                ('GRID_EXPORT','SUCCESS','grid-next',TIMESTAMPTZ '2026-01-02 00:00:00+09'),
                ('GRID_EXPORT','DENIED','grid-denied',TIMESTAMPTZ '2026-01-01 12:00:00+09')
                """);
        String filtered = "/api/admin/audit%s?keyword=grid-&outcome=SUCCESS&from=2026-01-01&to=2026-01-01&sort=occurredAt,asc";
        mockMvc.perform(get(filtered.formatted("")).session(auditorSession).param("page", "501").param("size", "20"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(10001))
                .andExpect(jsonPath("$.rows[0].requestId").value("grid-10001"));
        var csv = mockMvc.perform(get(filtered.formatted("/export")).session(auditorSession)
                        .param("columns", "requestId", "targetId"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8)
                .lines().toList();
        assertThat(csv).hasSize(10002);
        assertThat(csv.getFirst()).isEqualTo("\uFEFF\"요청ID\",\"대상ID\"");
        assertThat(csv.get(1)).isEqualTo("\"grid-1\",\"'=test\"");
        assertThat(csv.getLast()).isEqualTo("\"grid-10001\",\"'=test\"");
        mockMvc.perform(get("/api/admin/audit/export").session(auditorSession).param("columns", "unknown"))
                .andExpect(status().isBadRequest());

        // VIEWER does not have COURSE_RUN:READ_FINANCE, so finance columns must be stripped when saving preferences
        MockHttpSession viewerSession = loginAs("viewer.tester", "TestPass!2026#");
        mockMvc.perform(get("/api/admin/audit/export").session(viewerSession)).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/preferences/course-runs")
                        .session(viewerSession)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibleColumns\":[\"courseName\",\"revenue\",\"contractedInstructorFee\"],\"pageSize\":30}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visibleColumns.length()").value(1))
                .andExpect(jsonPath("$.visibleColumns[0]").value("courseName"))
                .andExpect(jsonPath("$.pageSize").value(30));
    }
}
