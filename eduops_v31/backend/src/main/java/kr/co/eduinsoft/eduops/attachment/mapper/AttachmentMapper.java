package kr.co.eduinsoft.eduops.attachment.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface AttachmentMapper {
    record Summary(UUID id, String originalName, long sizeBytes, OffsetDateTime createdAt) {}
    record Stored(UUID id, UUID ownerId, String originalName, String mediaType, long sizeBytes,
                  String sha256, String wrappedDek, byte[] nonce, UUID createdBy) {
        @Override public String toString() { return "Stored[REDACTED]"; }
    }

    String AVAILABLE = """
            FROM edu.attachment WHERE owner_type = 'COURSE_RUN' AND scan_status = 'CLEAN'
              AND (retention_until IS NULL OR retention_until >= (now() AT TIME ZONE 'Asia/Seoul')::date)
            """;

    @Select("SELECT id, original_name, size_bytes, created_at " + AVAILABLE +
            " AND owner_id = #{run} ORDER BY created_at DESC, id")
    List<Summary> list(@Param("run") UUID run);

    @Select("SELECT id, owner_id, original_name, media_type, size_bytes, sha256, wrapped_dek, nonce, created_by " +
            AVAILABLE + " AND id = #{id}")
    Stored find(@Param("id") UUID id);

    @Insert("""
            INSERT INTO edu.attachment(id, owner_type, owner_id, storage_key, original_name, media_type,
                size_bytes, sha256, wrapped_dek, nonce, scan_status, created_by)
            VALUES (#{id}, 'COURSE_RUN', #{ownerId}, CAST(#{id} AS text), #{originalName}, #{mediaType},
                #{sizeBytes}, #{sha256}, #{wrappedDek}, #{nonce}, 'CLEAN', #{createdBy})
            ON CONFLICT (id) DO NOTHING
            """)
    int insert(Stored file);
}
