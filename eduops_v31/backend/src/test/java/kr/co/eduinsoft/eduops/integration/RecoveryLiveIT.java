package kr.co.eduinsoft.eduops.integration;

import kr.co.eduinsoft.eduops.common.integration.ClamAvScanner;
import kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient;
import kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient.OpenBaoUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient.SensitiveField.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Two separate JVMs, run in order by verify-recovery.ps1 on disposable infrastructure.
@SpringBootTest(properties = {
        "spring.config.import=configtree:/drill/credentials/",
        "eduops.bao.rrn-key=payee-rrn", "eduops.bao.account-key=payee-account", "eduops.bao.holder-key=payee-holder",
        "eduops.bao.enabled=true", "eduops.bao.ca-file=/drill/ca.crt", "eduops.bao.timeout-millis=3000"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class RecoveryLiveIT {
    private static void diagnoseCrypto(MvcResult result) {
        if (result.getResolvedException() instanceof OpenBaoUnavailableException failure) {
            System.out.println("OpenBao recovery failure=" + failure.diagnostic());
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate db;
    @Autowired private OpenBaoTransitClient transit;
    @Autowired private PasswordEncoder passwords;
    @MockitoBean private ClamAvScanner scanner;

    private MockHttpSession login() throws Exception {
        when(scanner.scan(any())).thenReturn(ClamAvScanner.ScanResult.CLEAN);
        return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                .content("""
                        {"loginId":"restore.fixture","password":"TestPass!2026#"}
                        """)).andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private byte[] image() throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return bytes.toByteArray();
    }

    @Test
    void upload() throws Exception {
        UUID user = UUID.randomUUID(), org = UUID.randomUUID(), run = UUID.randomUUID(), id = UUID.randomUUID();
        db.update("INSERT INTO edu.employee_user(id,login_id,display_name,password_hash,must_change_password) VALUES (?,'restore.fixture','Fixture',?,false)",
                user, passwords.encode("TestPass!2026#"));
        db.update("INSERT INTO edu.user_role(user_id,role_code) VALUES (?,'ADMIN')", user);
        UUID payee = UUID.randomUUID(), revision = UUID.randomUUID();
        db.update("INSERT INTO edu.payee(id,type,legal_name) VALUES (?,'PERSON','Recovery fixture')", payee);
        db.update("""
                INSERT INTO edu.payee_secure(id,payee_id,revision_no,rrn_cipher,account_cipher,holder_cipher,created_by)
                VALUES (?,?,1,?,?,?,?)
                """, revision, payee, transit.encrypt(payee, revision, RRN, "synthetic-rrn"),
                transit.encrypt(payee, revision, BANK_ACCOUNT, "000-fixture"),
                transit.encrypt(payee, revision, ACCOUNT_HOLDER, "복구시험"), user);
        db.update("INSERT INTO edu.organization(id,name) VALUES (?,'Recovery fixture')", org);
        db.update("INSERT INTO edu.education_year(business_year) VALUES (2110) ON CONFLICT DO NOTHING");
        db.update("""
                INSERT INTO edu.education_season(business_year,season_code,start_date,end_date,sort_order)
                VALUES (2110,'WINTER',DATE '2110-01-01',DATE '2110-02-28',1) ON CONFLICT DO NOTHING
                """);
        db.update("""
                INSERT INTO edu.course_run(id,organization_id,course_name,business_year,season_code)
                VALUES (?,?,'Recovery fixture',2110,'WINTER')
                """, run, org);
        var file = new MockMultipartFile("file", "fixture.png", "image/png", image());
        mvc.perform(multipart("/api/attachments").file(file).param("courseRunId", run.toString())
                .session(login()).header("Idempotency-Key", id).with(csrf()))
                .andDo(RecoveryLiveIT::diagnoseCrypto).andExpect(status().isNoContent());
        assertThat(db.queryForObject("SELECT wrapped_dek LIKE 'vault:v%:%' FROM edu.attachment WHERE id=?", Boolean.class, id)).isTrue();
    }

    @Test
    void download() throws Exception {
        var row = db.queryForMap("""
                SELECT id,payee_id,rrn_cipher,account_cipher,holder_cipher FROM edu.payee_secure
                WHERE created_by=(SELECT id FROM edu.employee_user WHERE login_id='restore.fixture')
                """);
        UUID payee = (UUID) row.get("payee_id"), revision = (UUID) row.get("id");
        String account = (String) row.get("account_cipher");
        assertThat(transit.decrypt(payee, revision, RRN, (String) row.get("rrn_cipher"))).isEqualTo("synthetic-rrn");
        assertThat(transit.decrypt(payee, revision, BANK_ACCOUNT, account)).isEqualTo("000-fixture");
        assertThat(transit.decrypt(payee, revision, ACCOUNT_HOLDER, (String) row.get("holder_cipher"))).isEqualTo("복구시험");
        assertThatExceptionOfType(OpenBaoUnavailableException.class)
                .isThrownBy(() -> transit.decrypt(UUID.randomUUID(), revision, BANK_ACCOUNT, account));
        assertThatExceptionOfType(OpenBaoUnavailableException.class)
                .isThrownBy(() -> transit.decrypt(payee, UUID.randomUUID(), BANK_ACCOUNT, account));
        assertThatExceptionOfType(OpenBaoUnavailableException.class)
                .isThrownBy(() -> transit.decrypt(payee, revision, ACCOUNT_HOLDER, account));
        UUID id = db.queryForObject("SELECT id FROM edu.attachment", UUID.class);
        byte[] contents = mvc.perform(get("/api/attachments/" + id + "/download").session(login()))
                .andDo(RecoveryLiveIT::diagnoseCrypto)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(contents).isEqualTo(image());
        assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(contents)))
                .isEqualTo(db.queryForObject("SELECT sha256 FROM edu.attachment WHERE id=?", String.class, id));
    }
}
