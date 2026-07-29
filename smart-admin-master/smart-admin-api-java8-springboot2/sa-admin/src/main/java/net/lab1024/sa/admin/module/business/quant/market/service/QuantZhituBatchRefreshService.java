package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.ZhituApiClient;
import net.lab1024.sa.admin.module.business.quant.market.config.ZhituApiConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantExternalDataCacheDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantExternalDataCacheEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.ZhituBatchRefreshStatusVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 使用知兔当日剩余额度后台补全公司、财务和涨跌停资料。 */
@Slf4j
@Service
public class QuantZhituBatchRefreshService {

    private static final int MAX_CONSECUTIVE_FAILURES = 5;
    private static final long REQUEST_INTERVAL_MILLIS = 200L;

    @Resource private ZhituApiClient client;
    @Resource private ZhituApiConfig config;
    @Resource private ZhituApiQuotaService quotaService;
    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantExternalDataCacheDao cacheDao;
    @Resource private QuantZhituDataService zhituDataService;
    @Resource private QuantZhituBatchPlanner planner;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean running;
    private volatile int total;
    private volatile int processed;
    private volatile int success;
    private volatile int failed;
    private volatile int staleTotal;
    private volatile int skippedFresh;
    private volatile String currentSecurity;
    private volatile String currentDataType;
    private volatile String message = "尚未执行知兔资料批量补全";
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;

    public synchronized boolean startAsync() {
        if (!client.isConfigured()) {
            throw new BusinessException(config.isEnabled() ? "尚未配置知兔Token" : "知兔数据源未启用");
        }
        if (quotaService.remainingToday() <= 0) {
            throw new BusinessException("知兔今日请求额度已用完，请明日再试");
        }
        if (running) return false;
        running = true;
        total = 0;
        processed = 0;
        success = 0;
        failed = 0;
        staleTotal = 0;
        skippedFresh = 0;
        currentSecurity = null;
        currentDataType = null;
        message = "正在计算缺失和过期资料";
        startTime = LocalDateTime.now();
        finishTime = null;
        executor.submit(this::execute);
        return true;
    }

    public ZhituBatchRefreshStatusVO getStatus() {
        ZhituBatchRefreshStatusVO status = new ZhituBatchRefreshStatusVO();
        int used = config.isEnabled() ? quotaService.usedToday() : 0;
        status.setConfigured(client.isConfigured());
        status.setRunning(running);
        status.setDailyLimit(config.getDailyLimit());
        status.setUsedToday(used);
        status.setRemainingToday(Math.max(0, config.getDailyLimit() - used));
        status.setTotal(total);
        status.setProcessed(processed);
        status.setSuccess(success);
        status.setFailed(failed);
        status.setStaleTotal(staleTotal);
        status.setSkippedFresh(skippedFresh);
        status.setCurrentSecurity(currentSecurity);
        status.setCurrentDataType(currentDataType);
        status.setMessage(message);
        status.setStartTime(startTime);
        status.setFinishTime(finishTime);
        return status;
    }

    private void execute() {
        int consecutiveFailures = 0;
        boolean stoppedByFailures = false;
        try {
            int remaining = quotaService.remainingToday();
            List<QuantSecurityEntity> securities = securityDao.selectList(
                    new LambdaQueryWrapper<QuantSecurityEntity>()
                            .eq(QuantSecurityEntity::getSecurityType, "STOCK")
                            .eq(QuantSecurityEntity::getListedFlag, true)
                            .eq(QuantSecurityEntity::getDeletedFlag, false)
                            .orderByAsc(QuantSecurityEntity::getSecurityId));
            List<QuantExternalDataCacheEntity> caches = cacheDao.selectList(
                    new LambdaQueryWrapper<QuantExternalDataCacheEntity>()
                            .select(QuantExternalDataCacheEntity::getSecurityId,
                                    QuantExternalDataCacheEntity::getDataType,
                                    QuantExternalDataCacheEntity::getFetchedAt,
                                    QuantExternalDataCacheEntity::getExpiresAt)
                            .eq(QuantExternalDataCacheEntity::getProvider, "ZHITU")
                            .in(QuantExternalDataCacheEntity::getDataType, Arrays.asList(
                                    QuantZhituDataService.PROFILE,
                                    QuantZhituDataService.FINANCIAL,
                                    QuantZhituDataService.LIMIT_PRICE)));
            QuantZhituBatchPlanner.Plan plan = planner.plan(securities, caches, LocalDateTime.now(), remaining);
            total = plan.getItems().size();
            staleTotal = plan.getStaleTotal();
            skippedFresh = plan.getFreshTotal();
            if (total == 0) {
                message = staleTotal == 0 ? "公司、财务和涨跌停资料均在有效期内，无需消耗额度"
                        : "今日没有可用额度，未执行资料补全";
                return;
            }
            message = "正在使用今日剩余额度补全知兔持久资料";
            for (QuantZhituBatchPlanner.Item item : plan.getItems()) {
                if (quotaService.remainingToday() <= 0) break;
                currentSecurity = item.getSecurityName() + " " + item.getSymbol();
                currentDataType = zhituDataService.dataTypeLabel(item.getDataType());
                boolean refreshed = zhituDataService.refreshPersistentData(item.getSecurityId(), item.getDataType());
                processed++;
                if (refreshed) {
                    success++;
                    consecutiveFailures = 0;
                } else {
                    failed++;
                    consecutiveFailures++;
                    if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                        stoppedByFailures = true;
                        break;
                    }
                }
                if (processed < total) Thread.sleep(REQUEST_INTERVAL_MILLIS);
            }
            if (stoppedByFailures) {
                message = "连续5项更新失败，已停止任务以避免继续浪费额度；请检查知兔服务后重试";
            } else if (processed < total && quotaService.remainingToday() <= 0) {
                message = "今日知兔额度已用完，本次补全结束";
            } else {
                message = "知兔资料补全完成：成功" + success + "项，失败" + failed + "项";
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            message = "知兔资料补全任务已中断";
        } catch (RuntimeException ex) {
            message = "知兔资料补全异常终止：" + safeMessage(ex);
            log.error("知兔资料批量补全异常", ex);
        } finally {
            currentSecurity = null;
            currentDataType = null;
            finishTime = LocalDateTime.now();
            running = false;
        }
    }

    private String safeMessage(RuntimeException ex) {
        String value = ex.getMessage();
        if (value == null || value.trim().isEmpty()) return ex.getClass().getSimpleName();
        return value.length() <= 300 ? value : value.substring(0, 300);
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
