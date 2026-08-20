package net.lab1024.sa.admin.module.business.quant.market.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 外部数据源统一熔断配置。
 *
 * <p>用于保护 AKShare、TickFlow 和资讯研究等公开源/第三方源，避免连续异常时
 * 后端、页面刷新和定时任务继续高频打到不可用数据源。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "quant.data-source-circuit-breaker")
public class QuantDataSourceCircuitBreakerConfig {

    /** 是否启用统一熔断。 */
    private boolean enabled = true;

    /** 连续失败达到该次数后打开熔断。 */
    private int failureThreshold = 3;

    /** 普通异常熔断秒数。 */
    private int openSeconds = 60;

    /** 超时类异常熔断秒数。 */
    private int timeoutOpenSeconds = 120;

    /** 频率/额度限制类异常熔断秒数。 */
    private int rateLimitOpenSeconds = 180;

    /** 最短熔断秒数保护。 */
    private int minOpenSeconds = 10;

    /** 最长熔断秒数保护。 */
    private int maxOpenSeconds = 600;
}
