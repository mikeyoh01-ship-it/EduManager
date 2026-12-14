package kr.co.eduinsoft.eduops.audit.mapper;

import kr.co.eduinsoft.eduops.audit.domain.AuditEventRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.session.ResultHandler;

import java.time.OffsetDateTime;
import java.util.List;

@Mapper
public interface AuditMapper {

    void insert(AuditEventRecord record);

    List<AuditEventRecord> findPage(
            @Param("action") String action,
            @Param("outcome") String outcome,
            @Param("actorLoginId") String actorLoginId,
            @Param("keyword") String keyword,
            @Param("fromAt") OffsetDateTime fromAt,
            @Param("toAt") OffsetDateTime toAt,
            @Param("orderBy") String orderBy,
            @Param("offset") int offset,
            @Param("limit") int limit
    );

    void streamExport(
            @Param("action") String action,
            @Param("outcome") String outcome,
            @Param("actorLoginId") String actorLoginId,
            @Param("keyword") String keyword,
            @Param("fromAt") OffsetDateTime fromAt,
            @Param("toAt") OffsetDateTime toAt,
            @Param("orderBy") String orderBy,
            ResultHandler<AuditEventRecord> handler
    );

    long countFiltered(
            @Param("action") String action,
            @Param("outcome") String outcome,
            @Param("actorLoginId") String actorLoginId,
            @Param("keyword") String keyword,
            @Param("fromAt") OffsetDateTime fromAt,
            @Param("toAt") OffsetDateTime toAt
    );
}
