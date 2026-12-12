package com.vendora.common.web;

import com.vendora.common.error.ErrorCode;
import com.vendora.common.i18n.Messages;
import com.vendora.common.response.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

// Writes ApiResponse errors from servlet filters, where @RestControllerAdvice does not apply.
@Component
public class ApiErrorWriter {

    private final JsonMapper jsonMapper;
    private final Messages messages;

    public ApiErrorWriter(JsonMapper jsonMapper, Messages messages) {
        this.jsonMapper = jsonMapper;
        this.messages = messages;
    }

    public void writeSystem(HttpServletResponse response, HttpStatus status) throws IOException {
        write(
                response,
                status.value(),
                ApiResponse.systemError(
                        status.value(),
                        status.getReasonPhrase(),
                        messages.get("error.system." + status.value()),
                        MDC.get(RequestIdFilter.MDC_REQUEST_ID)));
    }

    public void writeBusiness(HttpServletResponse response, ErrorCode code) throws IOException {
        write(
                response,
                code.httpStatus().value(),
                ApiResponse.error(
                        code, messages.get(code.messageKey()), null, MDC.get(RequestIdFilter.MDC_REQUEST_ID)));
    }

    private void write(HttpServletResponse response, int status, ApiResponse<?> body) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        jsonMapper.writeValue(response.getOutputStream(), body);
    }
}
