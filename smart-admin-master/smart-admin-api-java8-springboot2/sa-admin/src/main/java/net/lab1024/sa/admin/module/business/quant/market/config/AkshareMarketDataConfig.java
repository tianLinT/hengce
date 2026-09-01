package net.lab1024.sa.admin.module.business.quant.market.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AKShare本地行情微服务配置。
 *
 * <p>Java后台只通过HTTP访问Python服务，不在JVM内加载Python依赖。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "akshare-market")
public class AkshareMarketDataConfig {

    /** 是否启用AKShare盘中行情。 */
    private boolean enabled = false;

    /** 本机或容器内AKShare服务地址。 */
    private String baseUrl = "http://127.0.0.1:18081";

    /** 建立连接超时毫秒数。 */
    private int connectTimeoutMillis = 3000;

    /** 读取行情响应超时毫秒数。 */
    private int readTimeoutMillis = 12000;

    /** 批量行业板块降级可能需要多次公开源请求，使用独立长超时。 */
    private int industryReadTimeoutMillis = 180000;

    /** Java端单标的快照缓存秒数。 */
    private int cacheSeconds = 5;

    /** 运行监控页主动探活缓存秒数，避免频繁打到Python服务。 */
    private int healthProbeCacheSeconds = 30;
}
