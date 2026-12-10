package kr.co.eduinsoft.eduops.organization.domain;

import java.util.UUID;

public record OrganizationSummary(UUID id, String name, boolean active, long version) {
}
