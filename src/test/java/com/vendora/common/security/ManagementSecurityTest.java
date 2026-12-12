package com.vendora.common.security;

import com.vendora.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.web.servlet.client.RestTestClient;

class ManagementSecurityTest extends AbstractIntegrationTest {

    @LocalManagementPort
    int managementPort;

    RestTestClient management;

    @BeforeEach
    void client() {
        management = RestTestClient.bindToServer(new JdkClientHttpRequestFactory())
                .baseUrl("http://localhost:" + managementPort)
                .build();
    }

    @Test
    void readinessProbe_worksWithoutToken() {
        management
                .get()
                .uri("/actuator/health/readiness")
                .exchange()
                .expectStatus()
                .isOk();
    }

    @Test
    void healthBody_hidesDetails() {
        management
                .get()
                .uri("/actuator/health")
                .exchange()
                .expectBody()
                .jsonPath("$.components")
                .doesNotExist();
    }

    @Test
    void otherEndpoints_stayProtected() {
        management.get().uri("/actuator/env").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void actuator_isNotServedOnApiPort() {
        http.get().uri("/actuator/health").exchange().expectStatus().isNotFound();
    }
}
