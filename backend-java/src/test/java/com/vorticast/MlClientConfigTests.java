package com.vorticast;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import com.vorticast.config.MlClientConfig;
import com.vorticast.config.MlServiceProperties;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

class MlClientConfigTests {

    @Test
    void sendsBodyWithoutOfferingHttp2Upgrade() throws Exception {
        AtomicReference<String> upgrade = new AtomicReference<>();
        AtomicReference<String> body = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/predict", exchange -> {
            upgrade.set(exchange.getRequestHeaders().getFirst("Upgrade"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            RestClient client = new MlClientConfig().mlRestClient(
                RestClient.builder(), new MlServiceProperties(baseUrl, 2000, 2000));
            client.post().uri("/predict").contentType(MediaType.APPLICATION_JSON)
                .body("{\"a\":1}").retrieve().toBodilessEntity();
        } finally {
            server.stop(0);
        }

        assertThat(body.get()).isEqualTo("{\"a\":1}");
        assertThat(upgrade.get()).as("HTTP/2 upgrade header").isNull();
    }
}
