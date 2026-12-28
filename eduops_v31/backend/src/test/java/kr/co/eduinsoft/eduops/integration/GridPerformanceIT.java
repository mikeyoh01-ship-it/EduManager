package kr.co.eduinsoft.eduops.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

// Only run against the disposable database in ops/docker/verify-performance.ps1.
@EnabledIfEnvironmentVariable(named = "EDUOPS_PERFORMANCE_TEST", matches = "isolated")
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GridPerformanceIT {
    private static final int USERS = 20;
    private static final int ROWS = 10001;
    private static final String FILTER = "year=2026&season=WINTER&sort=courseName,asc";
    private static final String CSV = "/api/course-runs/export?" + FILTER
            + "&columns=courseName&columns=organizationName&columns=revenue";
    @LocalServerPort int port;
    @Autowired JdbcTemplate db;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;

    @Test
    void listsAndExports() throws Exception {
        assertThat(db.queryForObject("SELECT current_database()", String.class)).isEqualTo("eduops_perf");
        String password = UUID.randomUUID().toString();
        seed(password);
        var clients = new ArrayList<HttpClient>();
        try {
            for (int i = 0; i < USERS; i++) {
                var cookies = new CookieManager();
                var client = HttpClient.newBuilder().cookieHandler(cookies).version(HttpClient.Version.HTTP_1_1).build();
                clients.add(client);
                login(client, cookies, "grid.test" + i, password);
            }
            System.out.printf("PERF sessions=%d rows=%d processors=%d heapLimitMiB=%d%n",
                    clients.size(), ROWS, Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() >> 20);
            measure(clients, 1, "warmup", this::readPage);
            double p95 = measure(clients, 10, "list", this::readPage);
            largeExport(clients.getFirst());
            measure(clients, 1, "parallelCsv", (client, offset) -> {
                var result = client.send(request(CSV + "&keyword=LOAD-000").GET().build(), HttpResponse.BodyHandlers.ofString());
                assertThat(result.statusCode()).isEqualTo(200);
                assertThat(result.body().lines().count()).isEqualTo(102); // 99 rows, header and two summary lines
            });
            assertThat(db.queryForObject("SELECT count(*) FROM edu.audit_event WHERE action = 'GRID_EXPORT'",
                    Integer.class)).isEqualTo(USERS + 1);
            var oversized = clients.getFirst().send(request("/api/course-runs?" + FILTER + "&size=500").GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(oversized.statusCode()).isEqualTo(200);
            assertThat(json.readTree(oversized.body()).get("rows").size()).isEqualTo(20);
            assertThat(p95).as("20-user list p95 in milliseconds").isLessThanOrEqualTo(2000);
        } finally {
            clients.forEach(HttpClient::close);
        }
    }

    private void seed(String password) {
        db.update("INSERT INTO edu.education_year (business_year) VALUES (2026) ON CONFLICT DO NOTHING");
        db.update("""
                INSERT INTO edu.education_season (business_year, season_code, start_date, end_date, sort_order)
                VALUES (2026, 'WINTER', DATE '2026-01-01', DATE '2026-02-28', 1) ON CONFLICT DO NOTHING
                """);
        UUID org = UUID.randomUUID();
        db.update("INSERT INTO edu.organization (id, name) VALUES (?, 'TestOrg')", org);
        db.update("""
                INSERT INTO edu.course_run (organization_id, course_name, business_year, season_code, status, revenue)
                SELECT ?, 'LOAD-' || lpad(n::text, 5, '0'), 2026, 'WINTER', 'CONFIRMED', 100
                FROM generate_series(1, ?) n
                """, org, ROWS);
        db.update("""
                WITH users AS (
                    INSERT INTO edu.employee_user (login_id, display_name, password_hash, active, must_change_password)
                    SELECT 'grid.test' || n, 'Synthetic ' || n, ?, true, false FROM generate_series(0, ?) n
                    RETURNING id
                ) INSERT INTO edu.user_role (user_id, role_code) SELECT id, 'ADMIN' FROM users
                """, encoder.encode(password), USERS - 1);
        db.execute("ANALYZE edu.course_run");
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(90));
    }

    private void login(HttpClient client, CookieManager cookies, String login, String password) throws Exception {
        var csrf = client.send(request("/api/auth/csrf").GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(csrf.statusCode()).isEqualTo(200);
        var token = cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow();
        var response = client.send(request("/api/auth/login")
                .header("X-XSRF-TOKEN", token.getValue()).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                        java.util.Map.of("loginId", login, "password", password)))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body()).get("loginId").asString()).isEqualTo(login);
    }

    private void readPage(HttpClient client, int index) throws Exception {
        int page = 1 + (index * 37) % 500;
        var response = client.send(request("/api/course-runs?" + FILTER + "&size=20&page=" + page).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        var body = json.readTree(response.body());
        assertThat(body.get("totalCount").asInt()).isEqualTo(ROWS);
        assertThat(body.get("totals").get("revenue").asString()).isEqualTo("1000100");
        assertThat(body.get("rows").size()).isEqualTo(20);
        assertThat(body.get("rows").get(0).get("courseName").asString())
                .isEqualTo(String.format(Locale.ROOT, "LOAD-%05d", (page - 1) * 20 + 1));
    }

    @FunctionalInterface
    interface Operation { void run(HttpClient client, int index) throws Exception; }

    private double measure(List<HttpClient> clients, int rounds, String label, Operation operation) throws Exception {
        var start = new CyclicBarrier(USERS);
        var times = new ArrayList<Long>();
        var failures = new ArrayList<Throwable>();
        try (var pool = Executors.newFixedThreadPool(USERS)) {
            for (int round = 0; round < rounds; round++) {
                List<Future<Long>> requests = new ArrayList<>();
                for (int i = 0; i < USERS; i++) {
                    int index = round * USERS + i;
                    var client = clients.get(i);
                    requests.add(pool.submit(() -> {
                        start.await(10, TimeUnit.SECONDS);
                        long begin = System.nanoTime();
                        operation.run(client, index);
                        return System.nanoTime() - begin;
                    }));
                }
                for (var request : requests) {
                    try {
                        times.add(request.get(100, TimeUnit.SECONDS));
                    } catch (java.util.concurrent.ExecutionException failure) {
                        failures.add(failure.getCause());
                    }
                }
            }
        }
        long[] sorted = times.stream().mapToLong(Long::longValue).sorted().toArray();
        double p95 = percentile(sorted, 95);
        System.out.printf(Locale.ROOT, "PERF %s users=%d requests=%d errors=%d p50Ms=%.2f p95Ms=%.2f maxMs=%.2f%n",
                label, USERS, USERS * rounds, failures.size(), percentile(sorted, 50), p95, percentile(sorted, 100));
        if (!failures.isEmpty()) throw new AssertionError(label + " failed", failures.getFirst());
        return p95;
    }

    private static double percentile(long[] sorted, int percentile) {
        return sorted.length == 0 ? Double.NaN : sorted[(sorted.length * percentile + 99) / 100 - 1] / 1e6;
    }

    private static long heap() {
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    private void largeExport(HttpClient client) throws Exception {
        long baseline = heap();
        var peak = new AtomicLong(baseline);
        long begin = System.nanoTime();
        long bytes = 0;
        try (var sampler = Executors.newSingleThreadScheduledExecutor()) {
            sampler.scheduleAtFixedRate(() -> peak.accumulateAndGet(heap(), Math::max), 0, 20, TimeUnit.MILLISECONDS);
            var response = client.send(request(CSV).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
            try (var reader = new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                assertThat(response.statusCode()).isEqualTo(200);
                String line;
                int number = 0;
                while ((line = reader.readLine()) != null) {
                    bytes += line.getBytes(StandardCharsets.UTF_8).length + 2;
                    if (number == 0) assertThat(line).isEqualTo("\uFEFF\"과정명\",\"기관\",\"매출\"");
                    else if (number <= ROWS) {
                        String expected = String.format(Locale.ROOT, "\"LOAD-%05d\",\"TestOrg\",\"100\"", number);
                        if (!expected.equals(line)) throw new AssertionError("CSV row mismatch " + number);
                    } else if (number == ROWS + 1) assertThat(line).contains("10001건");
                    else assertThat(line).isEqualTo("\"\",\"\",\"1000100\"");
                    number++;
                }
                assertThat(number).isEqualTo(ROWS + 3);
            }
        }
        System.out.printf(Locale.ROOT, "PERF largeCsv rows=%d bytes=%d elapsedMs=%.2f heapStartMiB=%.2f heapPeakMiB=%.2f%n",
                ROWS, bytes, (System.nanoTime() - begin) / 1e6, baseline / 1048576.0, peak.get() / 1048576.0);
    }
}
