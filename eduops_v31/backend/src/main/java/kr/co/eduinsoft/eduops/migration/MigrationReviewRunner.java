package kr.co.eduinsoft.eduops.migration;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

@Component
public class MigrationReviewRunner {
    private final String root;
    private final String script;
    private final ObjectMapper json;
    private final ReentrantLock lock = new ReentrantLock();

    public MigrationReviewRunner(@Value("${eduops.migration.root:}") String root,
                                 @Value("${eduops.migration.script:/opt/eduops/migration/admin_review.py}") String script,
                                 ObjectMapper json) {
        this.root = root;
        this.script = script;
        this.json = json;
    }

    public JsonNode execute(MigrationReviewController.Event event) {
        if (root.isBlank() || !Path.of(root).isAbsolute() || !Path.of(script).isAbsolute()) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "MIGRATION_NOT_CONFIGURED",
                    "이관 검토 폴더가 설정되지 않았습니다.");
        }
        if (!lock.tryLock()) {
            throw new BusinessException(HttpStatus.CONFLICT, "MIGRATION_BUSY", "다른 검토가 진행 중입니다. 잠시 후 다시 조회하세요.");
        }
        Process process = null;
        try {
            var builder = new ProcessBuilder("python3", "-I", "-B", script, root);
            builder.environment().clear();
            builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            process = builder.start();
            var stdout = process.getInputStream();
            int limit = 16 * 1024 * 1024;
            var read = new FutureTask<>(() -> {
                try (stdout) {
                    return stdout.readNBytes(limit + 1);
                }
            });
            Thread.startVirtualThread(read);
            try (var input = process.getOutputStream()) {
                if (event != null) input.write(json.writeValueAsBytes(event));
            }
            if (!process.waitFor(90, TimeUnit.SECONDS) || process.exitValue() != 0) throw new IOException();
            byte[] response = read.get(5, TimeUnit.SECONDS);
            if (response.length > limit) throw new IOException();
            var report = json.readTree(response);
            if (report.has("error")) {
                if ("STALE".equals(report.get("error").asString())) {
                    throw new BusinessException(HttpStatus.CONFLICT, "MIGRATION_STALE",
                            "배치 또는 검토 순번이 변경됐습니다. 다시 조회하세요.");
                }
                throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "MIGRATION_INVALID",
                        "원본·기준 파일, 검토 이력과 매핑 값을 확인하세요.");
            }
            if (!report.has("batch") || !report.has("queue")) throw new IOException();
            return report;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "MIGRATION_UNAVAILABLE",
                    "이관 검토 도구 실행에 실패했습니다. 최신 이력을 다시 확인하세요.");
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            lock.unlock();
        }
    }
}
