package net.lab1024.sa.admin.module.business.quant.market.client;

import net.lab1024.sa.admin.module.business.quant.market.config.TickFlowConfig;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Component;

@Component
public class TickFlowRateLimiter {

    private final TickFlowConfig config;
    private long windowStart = System.currentTimeMillis();
    private int requestCount;

    public TickFlowRateLimiter(TickFlowConfig config) {
        this.config = config;
    }

    public synchronized void acquire() {
        long now = System.currentTimeMillis();
        if (now - windowStart >= 60_000L) {
            windowStart = now;
            requestCount = 0;
        }
        if (requestCount >= config.getRealtime().getMaxRequestsPerMinute()) {
            throw new BusinessException("TickFlow免费额度已达到每分钟调用上限，请稍后刷新");
        }
        requestCount++;
    }
}
