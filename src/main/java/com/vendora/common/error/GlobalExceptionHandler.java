package com.vendora.common.error;

import com.vendora.common.i18n.Messages;
import com.vendora.common.response.ApiResponse;
import com.vendora.common.web.BodySizeLimitFilter;
import com.vendora.common.web.LogPaths;
import com.vendora.common.web.RequestIdFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.util.DisconnectedClientHelper;

// Single place that turns every exception into ApiResponse — nothing reaches Tomcat's error page.
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final Messages messages;
    private final ConstraintErrorMapper constraintErrorMapper;

    public GlobalExceptionHandler(Messages messages, ConstraintErrorMapper constraintErrorMapper) {
        this.messages = messages;
        this.constraintErrorMapper = constraintErrorMapper;
    }

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ApiResponse<Object>> business(BusinessException ex, HttpServletRequest request) {
        ErrorCode code = ex.errorCode();
        if (code == ErrorCode.TENANT_MISMATCH) {
            log.warn("Business error {} on {} {}", code.code(), request.getMethod(), LogPaths.of(request));
        } else {
            log.info("Business error {} on {} {}", code.code(), request.getMethod(), LogPaths.of(request));
        }
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(code.httpStatus());
        if (code == ErrorCode.RATE_LIMITED
                && ex.details() instanceof Map<?, ?> details
                && details.get("retryAfterSeconds") != null) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(details.get("retryAfterSeconds")));
        }
        // Explicit type: a client of the event stream accepts only text/event-stream and would get a 406 instead.
        return builder.contentType(MediaType.APPLICATION_JSON).body(error(code, ex.details(), ex.messageArgs()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiResponse<Object>> invalidBody(MethodArgumentNotValidException ex) {
        List<FieldErrorDto> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> new FieldErrorDto(e.getField(), e.getCode(), e.getDefaultMessage()))
                .toList();
        return validation(fieldErrors);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ApiResponse<Object>> invalidParameters(HandlerMethodValidationException ex) {
        List<FieldErrorDto> fieldErrors = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> new FieldErrorDto(
                                result.getMethodParameter().getParameterName(),
                                error.getCodes() == null || error.getCodes().length == 0
                                        ? "Invalid"
                                        : lastSegment(error.getCodes()[error.getCodes().length - 1]),
                                error.getDefaultMessage())))
                .toList();
        return validation(fieldErrors);
    }

    @ExceptionHandler(InvalidFieldsException.class)
    ResponseEntity<ApiResponse<Object>> invalidFields(InvalidFieldsException ex) {
        return validation(ex.fields().stream()
                .map(f -> new FieldErrorDto(f.field(), f.code(), messages.get(f.messageKey())))
                .toList());
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ApiResponse<Object>> constraintViolation(ConstraintViolationException ex) {
        List<FieldErrorDto> fieldErrors = ex.getConstraintViolations().stream()
                .map(v -> new FieldErrorDto(
                        v.getPropertyPath().toString(),
                        v.getConstraintDescriptor()
                                .getAnnotation()
                                .annotationType()
                                .getSimpleName(),
                        v.getMessage()))
                .toList();
        return validation(fieldErrors);
    }

    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class,
        MissingServletRequestParameterException.class,
        MultipartException.class
    })
    ResponseEntity<ApiResponse<Object>> malformed(Exception ex) {
        if (NestedExceptionUtils.getRootCause(ex) instanceof BodySizeLimitFilter.BodyTooLargeException) {
            return system(HttpStatus.CONTENT_TOO_LARGE);
        }
        log.info("Malformed request: {}", ex.getClass().getSimpleName());
        return ResponseEntity.badRequest().body(error(ErrorCode.MALFORMED_REQUEST, null));
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    ResponseEntity<ApiResponse<Object>> missingHeader(MissingRequestHeaderException ex) {
        ErrorCode code = "Idempotency-Key".equalsIgnoreCase(ex.getHeaderName())
                ? ErrorCode.IDEMPOTENCY_KEY_REQUIRED
                : ErrorCode.MALFORMED_REQUEST;
        return ResponseEntity.badRequest().body(error(code, null));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiResponse<Object>> tooLarge(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(ErrorCode.FILE_TOO_LARGE.httpStatus()).body(error(ErrorCode.FILE_TOO_LARGE, null));
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ApiResponse<Object>> optimisticLock(ObjectOptimisticLockingFailureException ex) {
        log.info("Optimistic lock conflict: {}", ex.getPersistentClassName());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(error(ErrorCode.CONCURRENT_UPDATE, null));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiResponse<Object>> dataIntegrity(DataIntegrityViolationException ex) {
        ErrorCode code = constraintErrorMapper.map(ex);
        if (code == ErrorCode.DATA_CONFLICT) {
            log.warn("Unmapped data integrity violation", ex);
        } else {
            log.info("Constraint violation mapped to {}", code.code());
        }
        return ResponseEntity.status(code.httpStatus()).body(error(code, null));
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiResponse<Object>> unauthenticated(AuthenticationException ex) {
        return system(HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    ResponseEntity<ApiResponse<Object>> forbidden(Exception ex, HttpServletRequest request) {
        log.warn("Access denied on {} {}", request.getMethod(), LogPaths.of(request));
        return system(HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiResponse<Object>> notFound(NoResourceFoundException ex) {
        return system(HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiResponse<Object>> methodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        return system(HttpStatus.METHOD_NOT_ALLOWED);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiResponse<Object>> unsupportedMediaType(HttpMediaTypeNotSupportedException ex) {
        return system(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
    }

    // No body: the client does not accept JSON.
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    ResponseEntity<Void> notAcceptable(HttpMediaTypeNotAcceptableException ex) {
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).build();
    }

    @ExceptionHandler(ServiceUnavailableException.class)
    ResponseEntity<ApiResponse<Object>> unavailable(ServiceUnavailableException ex, HttpServletRequest request) {
        log.error("Dependency down on {} {}: {}", request.getMethod(), LogPaths.of(request), ex.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "5")
                .contentType(MediaType.APPLICATION_JSON)
                .body(systemBody(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiResponse<Object>> unexpected(Exception ex, HttpServletRequest request) {
        // Normal end of an event stream, the only async response: nobody is left to answer. Not checked for other
        // requests, where a reset connection can also be the database.
        if (request.getDispatcherType() == DispatcherType.ASYNC
                && DisconnectedClientHelper.isClientDisconnectedException(ex)) {
            return null;
        }
        log.error("Unexpected error on {} {}", request.getMethod(), LogPaths.of(request), ex);
        String requestId = MDC.get(RequestIdFilter.MDC_REQUEST_ID);
        String message = messages.get("error.system.500", requestId);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiResponse.systemError(500, "Internal server error", message, requestId));
    }

    public ApiResponse<Object> systemBody(HttpStatus status) {
        return ApiResponse.systemError(
                status.value(),
                status.getReasonPhrase(),
                messages.get("error.system." + status.value()),
                MDC.get(RequestIdFilter.MDC_REQUEST_ID));
    }

    private ResponseEntity<ApiResponse<Object>> system(HttpStatus status) {
        return ResponseEntity.status(status).body(systemBody(status));
    }

    private ResponseEntity<ApiResponse<Object>> validation(List<FieldErrorDto> fieldErrors) {
        log.info(
                "Validation failed on fields {}",
                fieldErrors.stream().map(FieldErrorDto::field).toList());
        return ResponseEntity.badRequest().body(error(ErrorCode.VALIDATION, Map.of("fieldErrors", fieldErrors)));
    }

    private ApiResponse<Object> error(ErrorCode code, Object details, Object... args) {
        return ApiResponse.error(
                code, messages.get(code.messageKey(), args), details, MDC.get(RequestIdFilter.MDC_REQUEST_ID));
    }

    private static String lastSegment(String code) {
        int dot = code.lastIndexOf('.');
        return dot < 0 ? code : code.substring(dot + 1);
    }
}
