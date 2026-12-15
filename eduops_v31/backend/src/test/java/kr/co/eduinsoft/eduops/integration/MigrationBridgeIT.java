package kr.co.eduinsoft.eduops.integration;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.migration.MigrationReviewController.Event;
import kr.co.eduinsoft.eduops.migration.MigrationReviewController.Mapping;
import kr.co.eduinsoft.eduops.migration.MigrationReviewRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrationBridgeIT {
    @Test
    void recordsRealDecisionsAndComparesWithOfflineExport(@TempDir Path root) throws Exception {
        var scripts = Path.of(System.getProperty("migration.scripts", "../ops/migration")).toAbsolutePath();
        var fixture = new ProcessBuilder("python3", "-B", "-c", """
                import sys, shutil, pathlib, json
                from test_review_batch import BatchTest
                case = BatchTest()
                case.setUp()
                output = pathlib.Path(sys.argv[1])
                for source, name in [('education','education.xlsx'),('payments','payments.zip'),
                                     ('manifest','inventory.json'),('masters','masters.json')]:
                    shutil.copyfile(case.root / source, output / name)
                (output / 'history').mkdir()
                (output / 'target.json').write_text(json.dumps(case.after))
                case.doCleanups()
                """, root.toString()).directory(scripts.resolve("tests").toFile()).inheritIO().start();
        assertThat(fixture.waitFor()).isZero();
        var json = new ObjectMapper();
        var runner = new MigrationReviewRunner(root.toString(), scripts.resolve("admin_review.py").toString(), json);
        var initial = runner.execute(null);
        assertThat(initial.toString()).doesNotContain("PRIVATE");
        var batch = initial.get("batch").asString();
        var reviewer = UUID.randomUUID();
        var reject = new Event(batch, "1:1:2", 1, "REJECT", reviewer, UUID.randomUUID(), null);
        assertThat(runner.execute(reject).at("/queue/0/decision").asString()).isEqualTo("REJECT");
        assertThatThrownBy(() -> runner.execute(reject)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo("MIGRATION_STALE"));
        var approval = new Event(batch, "1:1:2", 2, "APPROVE", reviewer, UUID.randomUUID(),
                new Mapping("A", List.of("T2"), null));
        var report = runner.execute(approval);
        assertThat(report.at("/queue/0/history/1/reviewerId").asString()).isEqualTo(reviewer.toString());
        assertThat(report.get("status").asString()).isEqualTo("READY_FOR_COMPARISON");
        Files.writeString(root.resolve("after.json"), "{\"reviewSha256\":" + report.get("reviewSha256")
                + ",\"rows\":" + Files.readString(root.resolve("target.json")) + "}");
        assertThat(runner.execute(null).get("status").asString()).isEqualTo("MATCHED");
        Files.writeString(root.resolve("after.json"), "{}");
        assertThat(runner.execute(null).get("status").asString()).isEqualTo("INVALID_AFTER");
    }
}
