package kr.co.eduinsoft.eduops.platform;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.UUID;

public record PlatformProduct(UUID id, String name, boolean active, long version) {
    public record Create(@NotBlank @Size(max = 200) String name) { }
    public record Update(@NotBlank @Size(max = 200) String name, @NotNull Boolean active,
            @NotNull @PositiveOrZero Long version) { }
    public record Creation(UUID id, String name) { }
}
