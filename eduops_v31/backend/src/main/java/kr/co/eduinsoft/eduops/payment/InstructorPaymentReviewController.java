package kr.co.eduinsoft.eduops.payment;

import jakarta.validation.Valid;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/instructor-payments/{id}")
public class InstructorPaymentReviewController {
    private final InstructorPaymentReviewService service;

    public InstructorPaymentReviewController(InstructorPaymentReviewService service) {
        this.service = service;
    }

    @GetMapping("/review-result")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "REVIEW")
    public InstructorPaymentReview.Editor editor(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id) {
        return service.editor(actor, id);
    }

    @PatchMapping("/review-result")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "REVIEW")
    public void save(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody InstructorPaymentReview.Request request) {
        service.save(actor, id, request);
    }

    @GetMapping("/account-versions")
    @RequirePermission(resource = "PAYEE_SECURE", action = "LINK")
    public InstructorPaymentReview.Accounts accounts(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id) {
        return service.accounts(actor, id);
    }

    @PatchMapping("/account-version")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "PAYEE_SECURE", action = "LINK")
    public void link(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody InstructorPaymentReview.AccountRequest request) {
        service.link(actor, id, request);
    }
}
