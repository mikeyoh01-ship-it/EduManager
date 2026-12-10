package kr.co.eduinsoft.eduops.books.mapper;

import kr.co.eduinsoft.eduops.books.BookShipmentService.Shipment;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

public interface BookShipmentMapper {
    String findOrderStatus(@Param("scope") Scope scope);
    List<Shipment> findShipments(@Param("scope") Scope scope);
    Shipment findCreation(@Param("scope") Scope scope, @Param("key") UUID key);
    int insertShipment(@Param("scope") Scope scope, @Param("key") UUID key, @Param("shipment") Shipment shipment);

    record Scope(UUID orderId, UUID actorId, boolean globalAccess) { }
}
