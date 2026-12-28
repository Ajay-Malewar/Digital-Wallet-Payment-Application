package com.walletplatform.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "rate-limit.per-minute=2")
class RateLimitTest {

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @LocalServerPort
    int port;

    @Test
    void rejectsRequestsOverTheLimit() throws Exception {
        var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        var request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/v1/unknown")).build();

        assertEquals(404, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(404, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(429, client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
    }
}