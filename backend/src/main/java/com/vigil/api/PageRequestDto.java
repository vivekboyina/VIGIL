package com.vigil.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

public record PageRequestDto(@Min(1) @Max(100) Integer limit,
                             @Pattern(regexp = "(?s).*\\S.*", message = "Supply a nonblank cursor.") String cursor) {
    public PageRequestDto {
        limit = limit == null ? 25 : limit;
    }
}
