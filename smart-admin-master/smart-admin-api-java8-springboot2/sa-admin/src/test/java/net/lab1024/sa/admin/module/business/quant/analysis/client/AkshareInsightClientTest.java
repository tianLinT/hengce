package net.lab1024.sa.admin.module.business.quant.analysis.client;

import com.sun.net.httpserver.HttpServer;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantDataSourceCircuitBreakerConfig;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataSourceHealthService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AkshareInsightClientTest {

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void shouldEncodeChineseNewsKeywordExactlyOnce() throws IOException {
        AtomicReference<String> rawQuery = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/news/search", exchange -> {
            rawQuery.set(exchange.getRequestURI().getRawQuery());
            byte[] body = "{\"provider\":\"AKShare\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        AkshareMarketDataConfig config = new AkshareMarketDataConfig();
        config.setEnabled(true);
        config.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        AkshareInsightClient client = new AkshareInsightClient();
        ReflectionTestUtils.setField(client, "config", config);
        QuantDataSourceHealthService healthService = new QuantDataSourceHealthService();
        QuantDataSourceCircuitBreakerConfig circuitBreakerConfig = new QuantDataSourceCircuitBreakerConfig();
        circuitBreakerConfig.setEnabled(false);
        ReflectionTestUtils.setField(healthService, "circuitBreakerConfig", circuitBreakerConfig);
        ReflectionTestUtils.setField(client, "dataSourceHealthService", healthService);
        client.init();

        client.getNews("A股", "A股", "2026-07-30", "aggregate", 100, true);

        assertFalse(rawQuery.get().contains("%25E8"));
        assertTrue(URLDecoder.decode(rawQuery.get(), StandardCharsets.UTF_8.name())
                .contains("keyword=A股"));
    }
}
