package com.vendora.common.security;

import com.vendora.common.error.ErrorCode;
import com.vendora.common.web.ApiErrorWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

// Expired token -> ER-001-005 so the client knows to refresh; anything else -> system 401.
@Component
public class ApiAuthEntryPoint implements AuthenticationEntryPoint {

    private final ApiErrorWriter writer;

    public ApiAuthEntryPoint(ApiErrorWriter writer) {
        this.writer = writer;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException ex)
            throws IOException {
        if (request.getAttribute(JwtAuthFilter.TOKEN_ERROR_ATTR) instanceof CredentialsExpiredException) {
            writer.writeBusiness(response, ErrorCode.TOKEN_EXPIRED);
        } else {
            writer.writeSystem(response, HttpStatus.UNAUTHORIZED);
        }
    }
}
