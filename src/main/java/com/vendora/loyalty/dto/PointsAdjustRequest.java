package com.vendora.loyalty.dto;

import com.vendora.common.web.Text;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// CU4 (design ITER6 §9.1). points is not 0 (checked by the service); the member sees the note.
public record PointsAdjustRequest(
        @NotNull(message = "{validation.required}")
        @Min(value = -1_000_000, message = "{validation.points.range}")
        @Max(value = 1_000_000, message = "{validation.points.range}")
        Integer points,

        @NotNull(message = "{validation.required}")
        @Size(min = 1, max = 200, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String note) {

    public PointsAdjustRequest {
        note = Text.trimToNull(note);
    }
}
