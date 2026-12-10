package kr.co.eduinsoft.eduops.books.mapper;

import kr.co.eduinsoft.eduops.books.BookOrderRow;
import kr.co.eduinsoft.eduops.books.BookCostSummary;
import kr.co.eduinsoft.eduops.books.BookOrderItemsService;
import kr.co.eduinsoft.eduops.books.BookOrderCreationService.*;
import kr.co.eduinsoft.eduops.books.BookOrderUpdateService;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface BookOrderMapper {
    BookOrderUpdateService.DraftState findDraftState(@Param("id") UUID id, @Param("actorId") UUID actorId,
            @Param("globalAccess") boolean globalAccess);
    int updateDraft(@Param("id") UUID id, @Param("actorId") UUID actorId,
            @Param("globalAccess") boolean globalAccess, @Param("request") BookOrderUpdateService.Request request);
    List<BookOrderItemsService.Item> activeDraftItems(@Param("orderId") UUID orderId);
    int bumpDraftVersion(@Param("id") UUID id, @Param("actorId") UUID actorId,
            @Param("globalAccess") boolean globalAccess, @Param("version") long version);
    int updateDraftItem(@Param("orderId") UUID orderId, @Param("itemId") UUID itemId, @Param("actorId") UUID actorId,
            @Param("change") BookOrderItemsService.Change change);
    int removeDraftItem(@Param("orderId") UUID orderId, @Param("itemId") UUID itemId, @Param("actorId") UUID actorId);
    List<Option> organizations(@Param("actorId") UUID actorId, @Param("globalAccess") boolean globalAccess);
    List<Option> suppliers();
    List<Option> books();
    List<Integer> years();
    List<RunOption> runs(@Param("actorId") UUID actorId, @Param("globalAccess") boolean globalAccess);
    StoredCreation findCreation(@Param("actorId") UUID actorId, @Param("key") UUID key,
            @Param("globalAccess") boolean globalAccess);
    int insertOrder(@Param("id") UUID id, @Param("actorId") UUID actorId, @Param("globalAccess") boolean globalAccess,
            @Param("key") UUID key, @Param("fingerprint") String fingerprint, @Param("request") Request request);
    int insertItems(@Param("orderId") UUID orderId, @Param("items") List<Item> items);

    BigDecimal sumNetBookCost(@Param("filter") Filter filter);
    BookCostSummary summarizeBookCost(@Param("filter") Filter filter);

    long count(@Param("filter") Filter filter);

    List<BookOrderRow> findPage(@Param("filter") Filter filter, @Param("readFinance") boolean readFinance,
            @Param("limit") int limit, @Param("offset") long offset);

    record Filter(UUID userId, boolean globalAccess, Integer year, String keyword,
            LocalDate orderedFrom, LocalDate orderedBefore, UUID orderId, String season, UUID organizationId) { }
}
