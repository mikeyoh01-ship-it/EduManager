package kr.co.eduinsoft.eduops.platform;

import kr.co.eduinsoft.eduops.platform.mapper.PlatformRenewalMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

@Service
public class PlatformRenewalService {
    private final PlatformRenewalMapper mapper;

    public PlatformRenewalService(PlatformRenewalMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional
    public int generate(LocalDate businessDate) {
        return mapper.insertDueNotices(businessDate);
    }
}
