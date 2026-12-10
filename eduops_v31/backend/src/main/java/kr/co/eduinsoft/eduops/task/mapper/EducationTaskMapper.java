package kr.co.eduinsoft.eduops.task.mapper;

import org.apache.ibatis.annotations.Param;

public interface EducationTaskMapper {
    int synchronize(@Param("contractDays") int contractDays, @Param("orderDays") int orderDays,
                    @Param("preparationDays") int preparationDays, @Param("followUpDays") int followUpDays);
}
