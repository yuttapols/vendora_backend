package com.vendora.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

// Tomcat's RemoteIpValve already resolved the trusted proxy; never read X-Forwarded-For here.
@Component
public class ClientIpResolver {

    public String resolve(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}
