package com.vendora.common.error;

// A required dependency is down and continuing would be unsafe -> system 503.
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
