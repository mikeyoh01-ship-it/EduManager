package kr.co.eduinsoft.eduops.common;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.GlobalExceptionHandler;
import kr.co.eduinsoft.eduops.security.rbac.PermissionGuardInterceptor;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class ApiPrivacyTest {
    @Test
    void unannotatedBusinessHandlerIsDeniedEvenAtAnAuthPath() throws Exception {
        var guard = new PermissionGuardInterceptor(mock(AuditService.class));
        var handler = new HandlerMethod(this, getClass().getDeclaredMethod("unprotected"));
        var request = new MockHttpServletRequest("GET", "/api/auth/me");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/api/auth/me");
        assertThatThrownBy(() -> guard.preHandle(request, new MockHttpServletResponse(), handler))
                .isInstanceOf(AccessDeniedException.class).hasMessage("API permission not configured");
    }

    public void unprotected() {}

    @Test
    void exceptionsKeepCorrelationWithoutLoggingSubmittedValues() {
        var handler = new GlobalExceptionHandler();
        var logger = (Logger) LoggerFactory.getLogger(GlobalExceptionHandler.class);
        var events = new ListAppender<ILoggingEvent>();
        events.start();
        logger.addAppender(events);
        String marker = "private-fixture@example.invalid";
        try (var ignored = MDC.putCloseable("requestId", "privacy-test-01")) {
            var database = new DataIntegrityViolationException(marker);
            var unexpected = new IllegalStateException(marker, database);
            assertThat(handler.handleIntegrity(database).getBody().toString()).doesNotContain(marker);
            assertThat(handler.handleUnexpected(unexpected).getBody().toString()).doesNotContain(marker);
            assertThat(events.list).hasSize(2).allSatisfy(event -> {
                assertThat(event.getFormattedMessage()).contains("privacy-test-01").doesNotContain(marker);
                assertThat(event.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(events);
            events.stop();
        }
    }
}
