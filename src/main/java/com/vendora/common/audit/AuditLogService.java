package com.vendora.common.audit;

import com.vendora.common.security.CurrentPrincipal;
import com.vendora.common.security.PrincipalType;
import com.vendora.common.web.ClientIpResolver;
import java.sql.Types;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

// Records who changed what. Joins the caller's transaction, so a rolled-back action leaves no audit row.
// Only state changes and auth events go here, never reads, to keep the table small.
@Service
public class AuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final ClientIpResolver clientIp;
    private final Clock clock;

    public AuditLogService(JdbcClient jdbc, JsonMapper json, ClientIpResolver clientIp, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clientIp = clientIp;
        this.clock = clock;
    }

    public void record(
            AuditAction action, Long companyId, String entityType, Long entityId, Map<String, Object> detail) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        CurrentPrincipal actor = auth != null && auth.getPrincipal() instanceof CurrentPrincipal p ? p : null;
        recordAs(actor, action, companyId, entityType, entityId, detail);
    }

    public void recordAs(
            CurrentPrincipal actor,
            AuditAction action,
            Long companyId,
            String entityType,
            Long entityId,
            Map<String, Object> detail) {
        ClientIpResolver.ClientInfo client =
                RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                        ? clientIp.info(attributes.getRequest())
                        : null;
        String actorType = actorType(actor, client != null);
        jdbc.sql("""
                        INSERT INTO audit_logs (company_id, actor_type, actor_id, action, entity_type, entity_id,
                                                detail, ip, user_agent, created_at)
                        VALUES (:companyId, :actorType, :actorId, :action, :entityType, :entityId,
                                CAST(:detail AS jsonb), CAST(:ip AS inet), :userAgent, :createdAt)
                        """)
                .param("companyId", companyId, Types.BIGINT)
                .param("actorType", actorType)
                .param("actorId", actor == null ? null : actor.id(), Types.BIGINT)
                .param("action", action.name())
                .param("entityType", entityType, Types.VARCHAR)
                .param("entityId", entityId, Types.BIGINT)
                .param(
                        "detail",
                        detail == null || detail.isEmpty() ? null : json.writeValueAsString(detail),
                        Types.VARCHAR)
                .param("ip", client == null ? null : client.ip(), Types.VARCHAR)
                .param("userAgent", client == null ? null : client.userAgent(), Types.VARCHAR)
                .param("createdAt", clock.instant().atOffset(ZoneOffset.UTC))
                .update();
        log.info("Audit {} by {} on {} {}", action, actor == null ? actorType : actor.logId(), entityType, entityId);
    }

    private static String actorType(CurrentPrincipal actor, boolean inRequest) {
        if (actor == null) {
            return inRequest ? "GUEST" : "SYSTEM";
        }
        if (actor.type() == PrincipalType.CUSTOMER) {
            return "CUSTOMER";
        }
        return "SUPER_ADMIN".equals(actor.role()) ? "SUPER_ADMIN" : "STAFF";
    }
}
