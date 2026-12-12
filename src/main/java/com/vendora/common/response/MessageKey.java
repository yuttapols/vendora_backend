package com.vendora.common.response;

public record MessageKey(String key, Object[] args) {

    public static MessageKey of(String key, Object... args) {
        return new MessageKey(key, args);
    }
}
