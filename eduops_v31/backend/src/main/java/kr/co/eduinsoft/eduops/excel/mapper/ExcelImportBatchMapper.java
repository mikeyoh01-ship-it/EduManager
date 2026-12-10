package kr.co.eduinsoft.eduops.excel.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.UUID;

public interface ExcelImportBatchMapper {
    @Insert("""
            INSERT INTO edu.excel_import_batch (id, actor_id, template, file_hash, schema_version, expires_at)
            VALUES (#{id}, #{actorId}, #{template}, #{hash}, #{schemaVersion}, clock_timestamp() + interval '30 minutes')
            """)
    void create(@Param("id") UUID id, @Param("actorId") UUID actorId, @Param("template") String template, @Param("hash") String hash,
                @Param("schemaVersion") int schemaVersion);

    @Select("SELECT 1 FROM pg_advisory_xact_lock(724619, 1)")
    int lockImports();

    @Select("""
            SELECT COALESCE(registered_count, 0) FROM edu.excel_import_batch
            WHERE id = #{id} AND actor_id = #{actorId} AND file_hash = #{hash} AND schema_version = #{schemaVersion}
              AND template = #{template}
              AND (registered_count IS NOT NULL OR expires_at > clock_timestamp())
            """)
    Integer findEligible(@Param("id") UUID id, @Param("actorId") UUID actorId, @Param("template") String template, @Param("hash") String hash,
                         @Param("schemaVersion") int schemaVersion);

    @Select("""
            SELECT EXISTS (SELECT 1 FROM edu.excel_import_batch
                WHERE template = #{template} AND file_hash = #{hash} AND registered_count IS NOT NULL)
            """)
    boolean alreadyRegistered(@Param("template") String template, @Param("hash") String hash);

    @Update("UPDATE edu.excel_import_batch SET registered_count = #{count} WHERE id = #{id} AND registered_count IS NULL")
    int complete(@Param("id") UUID id, @Param("count") int count);
}
