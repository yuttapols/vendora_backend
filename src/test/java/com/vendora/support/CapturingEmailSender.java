package com.vendora.support;

import com.vendora.common.notification.EmailSender;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

@Primary
@Component
public class CapturingEmailSender implements EmailSender {

    public record Sent(String to, String subject, String html) {}

    private final List<Sent> sent = new CopyOnWriteArrayList<>();
    private final AtomicInteger failures = new AtomicInteger();

    @Override
    public void send(String to, String subject, String html) {
        if (failures.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            throw new IllegalStateException("smtp down");
        }
        sent.add(new Sent(to, subject, html));
    }

    public List<Sent> sent() {
        return sent;
    }

    public void failNext(int times) {
        failures.set(times);
    }

    public void reset() {
        sent.clear();
        failures.set(0);
    }
}
