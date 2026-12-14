package kr.co.eduinsoft.eduops.organization.web;

import jakarta.validation.Valid;
import kr.co.eduinsoft.eduops.organization.service.DirectoryService;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/organizations/{org}/directory")
public class DirectoryController {
    private final DirectoryService service;

    public DirectoryController(DirectoryService service) { this.service = service; }

    @GetMapping
    @RequirePermission(resource = "ORGANIZATION", action = "READ_CONTACT")
    public DirectoryService.Directory list(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID org) {
        return service.list(actor, org);
    }

    @PutMapping("/departments/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "ORGANIZATION", action = "MANAGE_CONTACT")
    public void department(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID org, @PathVariable UUID id,
            @Valid @RequestBody DirectoryService.DepartmentInput input) {
        service.saveDepartment(actor, org, id, input);
    }

    @PutMapping("/contacts/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "ORGANIZATION", action = "MANAGE_CONTACT")
    public void contact(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID org, @PathVariable UUID id,
            @Valid @RequestBody DirectoryService.ContactInput input) {
        service.saveContact(actor, org, id, input);
    }
}
