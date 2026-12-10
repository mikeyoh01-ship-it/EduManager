package kr.co.eduinsoft.eduops.security.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @GetMapping("/csrf")
    public CsrfResponse csrf(CsrfToken token) {
        return new CsrfResponse(token.getToken(), token.getHeaderName(), token.getParameterName());
    }

    @PostMapping("/login")
    public AuthService.AuthMeResponse login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        return authService.login(request.loginId(), request.password(), httpRequest, httpResponse);
    }

    @PostMapping("/logout")
    public Map<String, Object> logout(
            @AuthenticationPrincipal EduUserPrincipal principal,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        authService.logout(principal, httpRequest, httpResponse);
        return Map.of("loggedOut", true);
    }

    @GetMapping("/me")
    public AuthService.AuthMeResponse me(@AuthenticationPrincipal EduUserPrincipal principal) {
        return authService.toMeResponse(principal);
    }

    @PostMapping("/change-password")
    public AuthService.AuthMeResponse changePassword(
            @AuthenticationPrincipal EduUserPrincipal principal,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        return authService.changePassword(principal, request.currentPassword(), request.newPassword(), httpRequest, httpResponse);
    }

    public record CsrfResponse(String token, String headerName, String parameterName) {
    }

    public record LoginRequest(
            @NotBlank(message = "아이디를 입력해 주세요.") String loginId,
            @NotBlank(message = "비밀번호를 입력해 주세요.") String password
    ) {
    }

    public record ChangePasswordRequest(
            @NotBlank(message = "현재 비밀번호를 입력해 주세요.") String currentPassword,
            @NotBlank(message = "새 비밀번호를 입력해 주세요.") String newPassword
    ) {
    }
}
