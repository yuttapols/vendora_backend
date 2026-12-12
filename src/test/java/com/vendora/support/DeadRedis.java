package com.vendora.support;

import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

// Points at a closed port to simulate a Redis outage.
public final class DeadRedis {

    private DeadRedis() {}

    public static LettuceConnectionFactory connectionFactory() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory("127.0.0.1", 1);
        factory.afterPropertiesSet();
        factory.start();
        return factory;
    }
}
