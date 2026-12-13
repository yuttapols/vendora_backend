package com.vendora.common.ratelimit;

import com.vendora.common.security.SecurityUtils;
import com.vendora.common.tenant.SlugPolicy;
import com.vendora.common.web.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import java.util.Map;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.HandlerMapping;

@Aspect
@Component
public class RateLimitAspect {

    private final RateLimitService rateLimits;
    private final ClientIpResolver clientIp;
    private final SpelExpressionParser parser = new SpelExpressionParser();
    private final ParameterNameDiscoverer parameterNames = new DefaultParameterNameDiscoverer();

    public RateLimitAspect(RateLimitService rateLimits, ClientIpResolver clientIp) {
        this.rateLimits = rateLimits;
        this.clientIp = clientIp;
    }

    @Before("@annotation(limited)")
    public void check(JoinPoint call, RateLimited limited) {
        HttpServletRequest request =
                ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest();
        for (RateLimitRule rule : limited.value()) {
            rateLimits.consume(rule, key(rule, call, limited, request));
        }
    }

    private String key(RateLimitRule rule, JoinPoint call, RateLimited limited, HttpServletRequest request) {
        return switch (rule.scope()) {
            case IP -> clientIp.resolve(request);
            case IP_SLUG -> clientIp.resolve(request) + ":" + slug(request);
            case EMAIL -> email(call, limited, request);
            case SHOP -> String.valueOf(SecurityUtils.currentCompanyId());
            case USER -> SecurityUtils.current().logId();
            case SERVICE -> throw new IllegalStateException(rule + " needs a key from a service");
        };
    }

    private String email(JoinPoint call, RateLimited limited, HttpServletRequest request) {
        MethodSignature signature = (MethodSignature) call.getSignature();
        Object value = parser.parseExpression(limited.key())
                .getValue(new MethodBasedEvaluationContext(
                        call.getTarget(), signature.getMethod(), call.getArgs(), parameterNames));
        return value == null
                ? clientIp.resolve(request)
                : value.toString().trim().toLowerCase(Locale.ROOT);
    }

    private static String slug(HttpServletRequest request) {
        Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        Object slug = variables instanceof Map<?, ?> map ? map.get("slug") : null;
        return slug == null ? "-" : SlugPolicy.normalize(slug.toString());
    }
}
