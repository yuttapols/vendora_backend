package com.vendora.platform.dto;

import java.util.Map;

// sseConnections is 0 until live order updates exist (Iteration 3).
public record ConsoleSystemDto(
        String dbStatus, String redisStatus, long dbSizeBytes, Map<String, Long> outboxByStatus, int sseConnections) {}
