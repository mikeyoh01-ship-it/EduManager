package kr.co.eduinsoft.eduops.preference.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import kr.co.eduinsoft.eduops.preference.service.PreferenceService;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/preferences")
public class PreferenceController {

    private final PreferenceService preferenceService;

    public PreferenceController(PreferenceService preferenceService) {
        this.preferenceService = preferenceService;
    }

    @GetMapping("/{menu}")
    @RequirePermission(resource = "PREFERENCE", action = "READ")
    public PreferenceService.PreferenceDto get(
            @AuthenticationPrincipal EduUserPrincipal principal,
            @PathVariable String menu,
            @RequestParam(defaultValue = "") String historyType
    ) {
        return preferenceService.getPreference(principal, menu, historyType);
    }

    @PutMapping("/{menu}")
    @RequirePermission(resource = "PREFERENCE", action = "UPDATE")
    public PreferenceService.PreferenceDto update(
            @AuthenticationPrincipal EduUserPrincipal principal,
            @PathVariable String menu,
            @RequestParam(defaultValue = "") String historyType,
            @Valid @RequestBody UpdatePreferenceRequest request
    ) {
        return preferenceService.savePreference(principal, menu, historyType, request.visibleColumns(), request.pageSize());
    }

    public record UpdatePreferenceRequest(
            @NotNull List<String> visibleColumns,
            int pageSize
    ) {
    }
}
