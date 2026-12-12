package com.vendora.common.error;

public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;
    private final transient Object details;
    private final transient Object[] messageArgs;

    public BusinessException(ErrorCode errorCode) {
        this(errorCode, null);
    }

    public BusinessException(ErrorCode errorCode, Object details, Object... messageArgs) {
        super(errorCode.code());
        this.errorCode = errorCode;
        this.details = details;
        this.messageArgs = messageArgs;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public Object details() {
        return details;
    }

    public Object[] messageArgs() {
        return messageArgs;
    }
}
