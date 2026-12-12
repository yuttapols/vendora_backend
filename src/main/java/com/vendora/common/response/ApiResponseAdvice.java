package com.vendora.common.response;

import com.vendora.common.i18n.Messages;
import com.vendora.common.web.RequestIdFilter;
import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

// Fills the localized success message and requestId on every ApiResponse.
@RestControllerAdvice
public class ApiResponseAdvice implements ResponseBodyAdvice<Object> {

    private final Messages messages;

    public ApiResponseAdvice(Messages messages) {
        this.messages = messages;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(
            Object body,
            MethodParameter returnType,
            MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request,
            ServerHttpResponse response) {
        if (!(body instanceof ApiResponse<?> api)) {
            return body;
        }
        String message = api.displayMessage();
        if (message == null && api.messageKey() != null) {
            message = messages.get(api.messageKey().key(), api.messageKey().args());
        }
        String requestId = api.requestId() != null ? api.requestId() : MDC.get(RequestIdFilter.MDC_REQUEST_ID);
        return api.withMessage(message, requestId);
    }
}
