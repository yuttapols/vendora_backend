package com.vendora.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

// Tomcat's RemoteIpValve already resolved the trusted proxy; never read X-Forwarded-For here.
@Component
public class ClientIpResolver {

    private static final int MAX_USER_AGENT = 300;

    public record ClientInfo(String ip, String userAgent) {}

    public String resolve(HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        int zone = ip.indexOf('%');
        return zone < 0 ? ip : ip.substring(0, zone);
    }

    public ClientInfo info(HttpServletRequest request) {
        String agent = request.getHeader(HttpHeaders.USER_AGENT);
        if (agent != null && agent.length() > MAX_USER_AGENT) {
            agent = agent.substring(0, MAX_USER_AGENT);
        }
        return new ClientInfo(resolve(request), agent);
    }
}
