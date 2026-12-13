package kr.co.eduinsoft.eduops.attachment;

import kr.co.eduinsoft.eduops.attachment.mapper.AttachmentMapper;
import kr.co.eduinsoft.eduops.attachment.mapper.AttachmentMapper.Stored;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.common.integration.ClamAvScanner;
import kr.co.eduinsoft.eduops.common.integration.OpenBaoTransitClient;
import kr.co.eduinsoft.eduops.education.mapper.CourseRunMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

@Service
public class AttachmentService {
    private final AttachmentMapper files;
    private final CourseRunMapper runs;
    private final ClamAvScanner scanner;
    private final ObjectProvider<OpenBaoTransitClient> transit;
    private final AuditService audit;
    private final Path directory;
    private final SecureRandom random = new SecureRandom();

    public AttachmentService(AttachmentMapper files, CourseRunMapper runs, ClamAvScanner scanner,
            ObjectProvider<OpenBaoTransitClient> transit, AuditService audit, EduOpsProperties properties) {
        this.files = files;
        this.runs = runs;
        this.scanner = scanner;
        this.transit = transit;
        this.audit = audit;
        this.directory = Path.of(properties.getStorage().getDirectory()).resolve("course-evidence");
    }

    private void requireRun(EduUserPrincipal actor, UUID run) {
        if (!actor.hasPermission("COURSE_RUN", "READ") || !actor.hasPermission("ATTACHMENT", "READ"))
            throw new BusinessException(HttpStatus.FORBIDDEN, "ATTACHMENT_FORBIDDEN", "증빙 조회 권한이 없습니다.");
        boolean global = actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN");
        if (runs.findById(run, actor.getId(), global, false) == null) throw missing();
    }

    @Transactional(readOnly = true)
    public List<AttachmentMapper.Summary> list(EduUserPrincipal actor, UUID run) {
        requireRun(actor, run);
        return files.list(run);
    }

    @Transactional
    public void upload(EduUserPrincipal actor, UUID run, UUID id, MultipartFile upload) {
        requireRun(actor, run);
        if (upload.isEmpty() || upload.getSize() > AttachmentFormat.MAX_BYTES) throw AttachmentFormat.invalid();
        byte[] key = new byte[32], nonce = new byte[12];
        byte[] data = null;
        try (var input = upload.getInputStream()) {
            data = input.readNBytes(AttachmentFormat.MAX_BYTES + 1);
            if (data.length != upload.getSize()) throw AttachmentFormat.invalid();
            scan(data);
            String name = upload.getOriginalFilename();
            String type = upload.getContentType();
            AttachmentFormat.validate(name, type, data);
            String hash = digest(data);
            random.nextBytes(key);
            random.nextBytes(nonce);
            Stored file = new Stored(id, run, name, type, data.length, hash, bao().wrapFileKey(id, key), nonce, actor.getId());
            if (files.insert(file) == 0) {
                Stored prior = files.find(id);
                if (prior != null && prior.ownerId().equals(run) && actor.getId().equals(prior.createdBy())
                        && name.equals(prior.originalName()) && hash.equals(prior.sha256())) return;
                throw new BusinessException(HttpStatus.CONFLICT, "ATTACHMENT_CONFLICT", "이미 사용된 등록 요청입니다.");
            }
            byte[] encrypted = crypt(Cipher.ENCRYPT_MODE, file, key, data);
            Files.createDirectories(directory);
            Path path = directory.resolve(id.toString());
            try (var out = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW)) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCompletion(int status) {
                        if (status == STATUS_ROLLED_BACK) {
                            try { Files.deleteIfExists(path); }
                            catch (IOException ex) { throw new UncheckedIOException(ex); }
                        }
                    }
                });
                out.write(encrypted);
            }
            record(actor, file, "ATTACHMENT_CREATE");
        } catch (IOException | GeneralSecurityException ex) {
            throw unavailable();
        } finally {
            Arrays.fill(key, (byte) 0);
            if (data != null) Arrays.fill(data, (byte) 0);
        }
    }

    public record Download(String name, byte[] content) {}

    @Transactional
    public Download download(EduUserPrincipal actor, UUID id) {
        Stored file = files.find(id);
        if (file == null) throw missing();
        requireRun(actor, file.ownerId());
        byte[] key = bao().unwrapFileKey(id, file.wrappedDek());
        byte[] data = null;
        boolean success = false;
        try (var stream = Files.newInputStream(directory.resolve(id.toString()), LinkOption.NOFOLLOW_LINKS)) {
            byte[] encrypted = stream.readNBytes(AttachmentFormat.MAX_BYTES + 17);
            if (encrypted.length != file.sizeBytes() + 16 || encrypted.length > AttachmentFormat.MAX_BYTES + 16)
                throw unavailable();
            data = crypt(Cipher.DECRYPT_MODE, file, key, encrypted);
            if (!digest(data).equals(file.sha256())) throw unavailable();
            scan(data);
            record(actor, file, "ATTACHMENT_DOWNLOAD");
            success = true;
            return new Download(file.originalName(), data);
        } catch (IOException | GeneralSecurityException ex) {
            throw unavailable();
        } finally {
            Arrays.fill(key, (byte) 0);
            if (!success && data != null) Arrays.fill(data, (byte) 0);
        }
    }

    private OpenBaoTransitClient bao() {
        var client = transit.getIfAvailable();
        if (client == null) throw unavailable();
        return client;
    }

    private static byte[] crypt(int mode, Stored file, byte[] key, byte[] data) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, file.nonce()));
        cipher.updateAAD((file.id() + ":" + file.ownerId() + ":" + file.mediaType() + ":" + file.originalName())
                .getBytes(StandardCharsets.UTF_8));
        return cipher.doFinal(data);
    }

    private static String digest(byte[] data) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private void scan(byte[] data) throws IOException {
        var result = scanner.scan(new ByteArrayInputStream(data));
        if (result == ClamAvScanner.ScanResult.INFECTED)
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "ATTACHMENT_REJECTED", "파일 안전 검사에서 차단됐습니다.");
        if (result != ClamAvScanner.ScanResult.CLEAN) throw unavailable();
    }

    private void record(EduUserPrincipal actor, Stored file, String action) {
        audit.record(actor.getId(), actor.getLoginId(), action, "ATTACHMENT", file.id().toString(),
                "SUCCESS", Map.of("courseRunId", file.ownerId().toString(), "size", file.sizeBytes()));
    }

    private static BusinessException missing() {
        return new BusinessException(HttpStatus.NOT_FOUND, "ATTACHMENT_NOT_FOUND", "교육 또는 증빙을 찾을 수 없습니다.");
    }

    private static BusinessException unavailable() {
        return new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "ATTACHMENT_UNAVAILABLE",
                "증빙 검사, 암호화 또는 저장 서비스를 사용할 수 없습니다.");
    }
}
