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
        acquire(false);
    }

    /** Daily K sync may wait for the next quota window instead of failing a whole batch. */
    public synchronized void acquireBlocking() {
        acquire(true);
    }

    private void acquire(boolean waitForWindow) {
        int limit = Math.max(1, config.getRealtime().getMaxRequestsPerMinute());
        while (true) {
            long now = System.currentTimeMillis();
            if (now - windowStart >= 60_000L) {
                windowStart = now;
                requestCount = 0;
            }
            if (requestCount < limit) {
                requestCount++;
                return;
            }
            if (!waitForWindow) {
                throw new BusinessException("TickFlow免费额度已达到每分钟调用上限，请稍后刷新");
            }
            long waitMillis = Math.max(1L, 60_000L - (now - windowStart));
            try {
                wait(waitMillis);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new BusinessException("TickFlow限流等待被中断，请稍后重试");
            }
        }
    }
}
