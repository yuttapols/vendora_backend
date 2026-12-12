package com.vendora.common.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

class SmtpEmailSenderTest {

    @Test
    void sendsUtf8HtmlThroughRealSmtp() {
        try (GenericContainer<?> mailpit =
                new GenericContainer<>(DockerImageName.parse("axllent/mailpit:v1.21")).withExposedPorts(1025, 8025)) {
            mailpit.start();
            JavaMailSenderImpl smtp = new JavaMailSenderImpl();
            smtp.setHost(mailpit.getHost());
            smtp.setPort(mailpit.getMappedPort(1025));
            new SmtpEmailSender(smtp, "Vendora <no-reply@vendora.test>")
                    .send("owner@a.test", "ยืนยันอีเมล", "<p>สวัสดี</p>");
            String body = new String(RestTestClient.bindToServer(new JdkClientHttpRequestFactory())
                    .baseUrl("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025))
                    .build()
                    .get()
                    .uri("/api/v1/message/latest")
                    .exchange()
                    .expectBody()
                    .returnResult()
                    .getResponseBody());
            assertThat(body).contains("ยืนยันอีเมล", "สวัสดี", "no-reply@vendora.test", "owner@a.test");
        }
    }
}
