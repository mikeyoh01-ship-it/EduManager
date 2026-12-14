package kr.co.eduinsoft.eduops.books.mapper;

import kr.co.eduinsoft.eduops.books.BookCatalogService.Change;
import kr.co.eduinsoft.eduops.books.BookCatalogService.Entry;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

public interface BookCatalogMapper {
    int lockCatalog(@Param("kind") String kind);
    List<Entry> list(@Param("book") boolean book, @Param("keyword") String keyword,
                     @Param("active") Boolean active, @Param("offset") long offset);
    long count(@Param("book") boolean book, @Param("keyword") String keyword, @Param("active") Boolean active);
    Entry find(@Param("book") boolean book, @Param("id") UUID id);
    boolean duplicate(@Param("book") boolean book, @Param("id") UUID id, @Param("v") Change value);
    int insert(@Param("book") boolean book, @Param("id") UUID id, @Param("v") Change value, @Param("actor") UUID actor);
    int update(@Param("book") boolean book, @Param("id") UUID id, @Param("v") Change value, @Param("actor") UUID actor);
}
