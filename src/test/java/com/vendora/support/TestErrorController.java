package com.vendora.support;

import com.vendora.common.error.BusinessException;
import com.vendora.common.error.ErrorCode;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.response.MessageKey;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/__test")
@PreAuthorize("permitAll()")
public class TestErrorController {

    private final JdbcClient jdbc;

    public TestErrorController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public record SampleRequest(
            @NotBlank(message = "{validation.required}") String name,

            @Pattern(regexp = "^0[0-9]{8,9}$", message = "{validation.pattern.phone}")
            String phone) {}

    @GetMapping("/business")
    public ApiResponse<Void> business() {
        throw new BusinessException(ErrorCode.LAST_ADMIN);
    }

    @GetMapping("/locked")
    public ApiResponse<Void> locked() {
        throw new BusinessException(ErrorCode.ACCOUNT_LOCKED, null, 12);
    }

    @PostMapping("/validate")
    public ApiResponse<String> validate(@Valid @RequestBody SampleRequest request) {
        return ApiResponse.success(request.name());
    }

    @GetMapping("/boom")
    public ApiResponse<Void> boom() {
        throw new IllegalStateException("unexpected");
    }

    @PostMapping("/duplicate-slug")
    public ApiResponse<Void> duplicateSlug() {
        for (int i = 0; i < 2; i++) {
            jdbc.sql("INSERT INTO companies (slug, name, shop_type) VALUES ('dup-shop', 'Dup', 'RETAIL_QUEUE')")
                    .update();
        }
        return ApiResponse.success(null);
    }

    @GetMapping("/success-key")
    public ApiResponse<String> successWithKey() {
        return ApiResponse.success("ok", MessageKey.of("success.staff.invited"));
    }

    @GetMapping("/mdc")
    public ApiResponse<Map<String, String>> mdc() {
        Map<String, String> values = new HashMap<>();
        values.put("requestId", MDC.get("requestId"));
        values.put("client", MDC.get("client"));
        values.put("clientVersion", MDC.get("clientVersion"));
        return ApiResponse.success(values);
    }
}
