package net.lab1024.sa.admin.module.business.quant.market.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "tickflow")
public class TickFlowConfig {

    private boolean enabled = true;

    private String baseUrl = "https://api.tickflow.org";

    private String apiKey = "";

    private Realtime realtime = new Realtime();

    @Data
    public static class Realtime {
        private int maxRequestsPerMinute = 10;
        private int maxSymbolsPerRequest = 5;
        private int cacheSeconds = 30;
    }
}
