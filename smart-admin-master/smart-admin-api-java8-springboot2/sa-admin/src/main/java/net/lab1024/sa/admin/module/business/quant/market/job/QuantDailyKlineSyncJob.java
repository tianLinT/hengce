package net.lab1024.sa.admin.module.business.quant.market.job;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.config.TickFlowConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.KlineBatchSyncStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import net.lab1024.sa.base.module.support.job.core.SmartJob;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class QuantDailyKlineSyncJob implements SmartJob {

    @Resource private QuantSecurityDao quantSecurityDao;
    @Resource private QuantMarketService quantMarketService;
    @Resource private TickFlowConfig tickFlowConfig;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean running;
    private volatile int total;
    private volatile int processed;
    private volatile int success;
    private volatile int failed;
    private volatile int skipped;
    private volatile String currentSecurity;
    private volatile String message = "尚未执行批量同步";

    @Override
    public String run(String param) {
        synchronized (this) {
            if (running) return "日K批量同步正在执行中";
            running = true;
        }
        return execute(parseCount(param));
    }

    public synchronized boolean startAsync(int count) {
        if (running) return false;
        running = true;
        executor.submit(() -> execute(Math.max(1, Math.min(10000, count))));
        return true;
    }

    public KlineBatchSyncStatusVO getStatus() {
        KlineBatchSyncStatusVO status = new KlineBatchSyncStatusVO();
        status.setRunning(running);
        status.setTotal(total);
        status.setProcessed(processed);
        status.setSuccess(success);
        status.setFailed(failed);
        status.setSkipped(skipped);
        status.setCurrentSecurity(currentSecurity);
        status.setMessage(message);
        return status;
    }

    private String execute(int count) {
        List<QuantSecurityEntity> allSecurities = quantSecurityDao.selectList(new LambdaQueryWrapper<QuantSecurityEntity>()
                .eq(QuantSecurityEntity::getDeletedFlag, false)
                .eq(QuantSecurityEntity::getListedFlag, true)
                .in(QuantSecurityEntity::getSecurityType, "STOCK", "ETF"));
        boolean fullSync = count >= 250;
        List<QuantSecurityEntity> securities = fullSync ? allSecurities.stream()
                .filter(item -> !Boolean.TRUE.equals(item.getFullKlineSyncedFlag()))
                .collect(Collectors.toList()) : allSecurities;
        skipped = fullSync ? allSecurities.size() - securities.size() : 0;
        total = securities.size();
        processed = 0;
        success = 0;
        failed = 0;
        message = count >= 250 ? "完整日K同步进行中（每只500根）" : "增量日K同步进行中（每只" + count + "根）";
        long interval = Math.max(1000L, 60_000L /
                Math.max(1, tickFlowConfig.getRealtime().getMaxRequestsPerMinute()) + 200L);
        try {
            for (QuantSecurityEntity security : securities) {
                currentSecurity = security.getSecurityName() + " " + security.getSymbol();
                try {
                    KlineQueryForm form = new KlineQueryForm();
                    form.setSecurityId(security.getSecurityId());
                    form.setCount(count);
                    form.setAdjustType("forward");
                    quantMarketService.syncDailyKlines(form);
                    success++;
                } catch (Exception ex) {
                    failed++;
                }
                processed++;
                if (processed < total) {
                    try {
                        Thread.sleep(interval);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        } finally {
            running = false;
            currentSecurity = null;
            message = "日K同步完成：成功" + success + "只，失败" + failed + "只，跳过已完整同步" + skipped + "只，每只拉取最近" + count + "根";
        }
        return message;
    }

    private int parseCount(String param) {
        try {
            return Math.max(1, Math.min(60, Integer.parseInt(param)));
        } catch (Exception ignored) {
            return 5;
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
