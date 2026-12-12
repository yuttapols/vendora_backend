package com.vendora.common.response;

public record ApiResponse<T>(
        String status, String errorCode, String errorDesc, String displayMessage, T data, String requestId) {

    public static final String STATUS_COMPLETE = "C";
    public static final String STATUS_ERROR = "E";
    public static final String SUCCESS_CODE = "0000";
    public static final String SUCCESS_DESC = "SUCCESS";

    public static <T> ApiResponse<T> success(T data) {
        return success(data, null);
    }

    public static <T> ApiResponse<T> success(T data, String displayMessage) {
        return new ApiResponse<>(STATUS_COMPLETE, SUCCESS_CODE, SUCCESS_DESC, displayMessage, data, null);
    }
}
