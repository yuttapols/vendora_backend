package com.vendora.platform.dto;

import java.time.Instant;
import java.util.Map;

public record AuditLogDto(
        long id,
        Long companyId,
        String actorType,
        Long actorId,
        String action,
        String entityType,
        Long entityId,
        Map<String, Object> detail,
        String ip,
        Instant createdAt) {}
