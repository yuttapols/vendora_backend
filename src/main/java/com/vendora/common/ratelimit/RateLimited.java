package com.vendora.common.ratelimit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimited {

    // All of them are consumed, in this order.
    RateLimitRule[] value();

    // SpEL on the method arguments, required for EMAIL rules, e.g. "#req.email()".
    String key() default "";
}
