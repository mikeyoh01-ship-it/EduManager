package kr.co.eduinsoft.eduops.platform.mapper;

import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;

public interface PlatformRenewalMapper {
    int insertDueNotices(@Param("businessDate") LocalDate businessDate);
}
