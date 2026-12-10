package kr.co.eduinsoft.eduops.books.mapper;

import kr.co.eduinsoft.eduops.books.BookReturnController.Request;
import kr.co.eduinsoft.eduops.books.BookReturnService.Entry;
import kr.co.eduinsoft.eduops.books.mapper.BookShipmentMapper.Scope;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

public interface BookReturnMapper {
    String lockOrder(@Param("scope") Scope scope);
    List<Entry> findReturns(@Param("scope") Scope scope, @Param("finance") boolean finance);
    Entry findCreation(@Param("scope") Scope scope, @Param("key") UUID key);
    boolean containsItem(@Param("orderId") UUID orderId, @Param("itemId") UUID itemId);
    int insertReturn(@Param("scope") Scope scope, @Param("key") UUID key,
            @Param("id") UUID id, @Param("request") Request request);
}
