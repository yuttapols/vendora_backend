package com.vendora.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.vendora.support.AbstractIntegrationTest;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;

class BodySizeLimitTest extends AbstractIntegrationTest {

    @Test
    void jsonOver256Kb_isRefusedBeforeParsing() throws Exception {
        HttpResponse<String> response = login(BodyPublishers.ofString(json(300_000)));
        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("\"errorCode\":\"413\"");
    }

    // No Content-Length: the bytes must be counted while reading.
    @Test
    void chunkedJsonOver256Kb_isRefused() throws Exception {
        byte[] body = json(300_000).getBytes();
        HttpResponse<String> response = login(BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)));
        assertThat(response.statusCode()).isEqualTo(413);
        assertThat(response.body()).contains("\"errorCode\":\"413\"");
    }

    @Test
    void jsonUnderTheLimit_isParsed() throws Exception {
        byte[] body = json(200_000).getBytes();
        assertThat(login(BodyPublishers.ofByteArray(body)).body()).contains("ER-000-001");
        assertThat(login(BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(body)))
                        .body())
                .contains("ER-000-001");
    }

    private HttpResponse<String> login(BodyPublisher body) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(
                    HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/login"))
                            .version(HttpClient.Version.HTTP_1_1)
                            .header("Content-Type", "application/json")
                            .POST(body)
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        }
    }

    private static String json(int passwordLength) {
        return "{\"email\":\"a@a.test\",\"password\":\"" + "x".repeat(passwordLength) + "\"}";
    }
}
