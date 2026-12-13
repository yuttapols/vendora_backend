package com.vendora.support;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

// Counts every SQL statement prepared on a request thread (JdbcClient and Hibernate alike), so a test can assert
// how many queries an endpoint runs. Background jobs run on other threads and are not counted.
public class QueryCounter {

    public final List<String> statements = new CopyOnWriteArrayList<>();

    public void reset() {
        statements.clear();
    }

    private void record(String sql) {
        String thread = Thread.currentThread().getName();
        if (thread.startsWith("tomcat-handler") || thread.startsWith("http-nio")) {
            statements.add(sql);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    public static class Config {

        @Bean
        static QueryCounter queryCounter() {
            return new QueryCounter();
        }

        @Bean
        static BeanPostProcessor countingDataSource(
                org.springframework.beans.factory.ObjectProvider<QueryCounter> counter) {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String name) {
                    return bean instanceof DataSource ds ? wrap(ds, counter.getObject()) : bean;
                }
            };
        }
    }

    static DataSource wrap(DataSource target, QueryCounter counter) {
        InvocationHandler handler = (proxy, method, args) -> {
            Object result = invoke(target, method, args);
            return result instanceof Connection c && method.getName().equals("getConnection")
                    ? connection(c, counter)
                    : result;
        };
        return (DataSource)
                Proxy.newProxyInstance(QueryCounter.class.getClassLoader(), new Class<?>[] {DataSource.class}, handler);
    }

    private static Connection connection(Connection target, QueryCounter counter) {
        InvocationHandler handler = (proxy, method, args) -> {
            String name = method.getName();
            if ((name.equals("prepareStatement") || name.equals("prepareCall")) && args != null) {
                counter.record((String) args[0]);
            } else if (name.equals("createStatement")) {
                counter.record("<statement>");
            }
            return invoke(target, method, args);
        };
        return (Connection)
                Proxy.newProxyInstance(QueryCounter.class.getClassLoader(), new Class<?>[] {Connection.class}, handler);
    }

    private static Object invoke(Object target, java.lang.reflect.Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
