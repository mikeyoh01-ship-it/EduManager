package kr.co.eduinsoft.eduops.common.csv;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Component
public class CsvExportInterceptor implements HandlerInterceptor {
    private final Semaphore slots;

    public CsvExportInterceptor(@Value("${spring.datasource.hikari.maximum-pool-size:10}") int poolSize) {
        // Each snapshot needs a second connection to commit its independent audit event.
        slots = new Semaphore(poolSize / 2, true);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        try {
            if (slots.tryAcquire(10, TimeUnit.SECONDS)) return true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "EXPORT_BUSY",
                "동시 다운로드 요청이 많습니다. 잠시 후 다시 시도하세요.");
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        slots.release();
    }
}
