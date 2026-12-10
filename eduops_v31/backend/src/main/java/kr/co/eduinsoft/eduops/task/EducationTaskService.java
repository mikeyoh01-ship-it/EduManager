package kr.co.eduinsoft.eduops.task;

import kr.co.eduinsoft.eduops.task.mapper.EducationTaskMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EducationTaskService {
    private final EducationTaskMapper mapper;
    private final int contractDays;
    private final int orderDays;
    private final int preparationDays;
    private final int followUpDays;

    public EducationTaskService(EducationTaskMapper mapper,
                                @Value("${eduops.tasks.education.contract-lead-days:14}") int contractDays,
                                @Value("${eduops.tasks.education.order-lead-days:7}") int orderDays,
                                @Value("${eduops.tasks.education.preparation-lead-days:3}") int preparationDays,
                                @Value("${eduops.tasks.education.follow-up-days:7}") int followUpDays) {
        if (contractDays < 0 || orderDays < 0 || preparationDays < 0 || followUpDays < 0) {
            throw new IllegalArgumentException("Education task offsets must be nonnegative");
        }
        this.mapper = mapper;
        this.contractDays = contractDays;
        this.orderDays = orderDays;
        this.preparationDays = preparationDays;
        this.followUpDays = followUpDays;
    }

    @Transactional
    public int synchronize() {
        return mapper.synchronize(contractDays, orderDays, preparationDays, followUpDays);
    }
}
