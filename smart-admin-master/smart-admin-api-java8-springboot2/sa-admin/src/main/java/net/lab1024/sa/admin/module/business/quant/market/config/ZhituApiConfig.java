package net.lab1024.sa.admin.module.business.quant.market.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "zhitu")
public class ZhituApiConfig {

    private boolean enabled = false;
    private String baseUrl = "https://api.zhituapi.com";
    private String token = "";
    private int dailyLimit = 200;
    private int quoteCacheSeconds = 60;
    private int intradayKCacheSeconds = 60;
    private int profileCacheHours = 168;
    private int financialCacheHours = 24;
    private int limitPriceCacheHours = 12;
}
