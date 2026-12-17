package com.vendora.ordering.dto;

import com.vendora.common.web.Text;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

// More than 50 items is ER-004-002, checked by the service. guestName is required for guests only (BR-O6).
// pointsToRedeem > 0 needs a signed-in member (ER-001-015).
public record QueueOrderRequest(
        @NotEmpty(message = "{validation.required}")
        List<@NotNull(message = "{validation.required}") @Valid OrderItemRequest> items,

        @Size(max = 40, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String guestName,

        @Pattern(regexp = "0[0-9]{8,9}", message = "{validation.pattern.phone}")
        String guestPhone,

        @Email(regexp = Text.ASCII, message = "{validation.email}") @Size(max = 254, message = "{validation.maxLength}")
        String guestEmail,

        @Size(max = 200, message = "{validation.maxLength}")
        @Pattern(regexp = Text.NO_CONTROL, message = "{validation.noControlChars}")
        String note,

        @NotNull(message = "{validation.required}")
        @Pattern(regexp = "CASH|PROMPTPAY|BANK_TRANSFER", message = "{validation.oneOf}")
        String paymentMethod,

        // Design ITER6 §5.2: points the signed-in member redeems on this order. Missing = 0.
        @Min(value = 0, message = "{validation.points.range}")
        @Max(value = 1_000_000, message = "{validation.points.range}")
        Integer pointsToRedeem) {

    public QueueOrderRequest {
        guestName = Text.trimToNull(guestName);
        guestPhone = Text.trimToNull(guestPhone);
        guestEmail = Text.trimToNull(guestEmail);
        note = Text.trimToNull(note);
        pointsToRedeem = pointsToRedeem == null ? 0 : pointsToRedeem;
    }

    @Override
    public String toString() {
        return "QueueOrderRequest[***]";
    }
}
