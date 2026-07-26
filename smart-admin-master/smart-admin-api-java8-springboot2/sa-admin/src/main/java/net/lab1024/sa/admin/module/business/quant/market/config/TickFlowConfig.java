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

    /** 无独立交易日历接口时，用于生成A股交易日历的基准指数。 */
    private String calendarBenchmarkSymbol = "000001.SH";

    private int calendarLookbackCount = 1800;

    private Realtime realtime = new Realtime();

    @Data
    public static class Realtime {
        private int maxRequestsPerMinute = 10;
        private int maxSymbolsPerRequest = 5;
        private int cacheSeconds = 30;
    }
}
