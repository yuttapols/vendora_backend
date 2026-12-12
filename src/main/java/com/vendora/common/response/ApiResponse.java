package com.vendora.common.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.vendora.common.error.ErrorCode;

public record ApiResponse<T>(
        String status,
        String errorCode,
        String errorDesc,
        String displayMessage,
        T data,
        String requestId,
        @JsonIgnore MessageKey messageKey) {

    public static final String STATUS_COMPLETE = "C";
    public static final String STATUS_ERROR = "E";
    public static final String SUCCESS_CODE = "0000";
    public static final String SUCCESS_DESC = "SUCCESS";
    public static final String DEFAULT_SUCCESS_KEY = "success.default";

    public static <T> ApiResponse<T> success(T data) {
        return success(data, MessageKey.of(DEFAULT_SUCCESS_KEY));
    }

    public static <T> ApiResponse<T> success(T data, MessageKey messageKey) {
        return new ApiResponse<>(STATUS_COMPLETE, SUCCESS_CODE, SUCCESS_DESC, null, data, null, messageKey);
    }

    public static <T> ApiResponse<T> error(ErrorCode code, String displayMessage, T details, String requestId) {
        return new ApiResponse<>(
                STATUS_ERROR, code.code(), code.description(), displayMessage, details, requestId, null);
    }

    public static <T> ApiResponse<T> systemError(
            int httpStatus, String description, String displayMessage, String requestId) {
        return new ApiResponse<>(
                STATUS_ERROR, String.valueOf(httpStatus), description, displayMessage, null, requestId, null);
    }

    public ApiResponse<T> withMessage(String resolvedMessage, String resolvedRequestId) {
        return new ApiResponse<>(status, errorCode, errorDesc, resolvedMessage, data, resolvedRequestId, null);
    }

    public boolean isSuccess() {
        return STATUS_COMPLETE.equals(status);
    }
}
