package com.vendora.common.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.regex.Pattern;

// The only way a request path may reach a log: order, bill and table tokens are keys to someone's order.
public final class LogPaths {

    // Everything after /public/shops/{slug}/{resource}/, so a new or percent-encoded resource is cut too.
    private static final Pattern TOKEN = Pattern.compile("^(/api/v1/public/shops/[^/]+/[^/]+/[^/]{1,6})[^/]*");

    private LogPaths() {}

    public static String of(HttpServletRequest request) {
        return TOKEN.matcher(request.getRequestURI()).replaceFirst("$1***");
    }
}
