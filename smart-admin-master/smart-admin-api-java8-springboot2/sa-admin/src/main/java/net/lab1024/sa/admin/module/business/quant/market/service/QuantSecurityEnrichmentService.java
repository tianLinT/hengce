package net.lab1024.sa.admin.module.business.quant.market.service;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityIndustryHistoryDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantSecurityEnrichmentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityIndustryHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityEnrichmentStatusVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/** 分批补齐巨潮官方上市资料和统一行业历史，支持暂停、续跑及失败重试。 */
@Slf4j
@Service
public class QuantSecurityEnrichmentService {

    @Resource
    private AkshareSecurityDataClient akshareSecurityDataClient;
    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantSecurityIndustryHistoryDao historyDao;
    @Resource
    private PlatformTransactionManager transactionManager;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-security-cninfo-enrichment");
        thread.setDaemon(true);
        return thread;
    });
    private final List<QuantSecurityEntity> queue = new ArrayList<>();
    private final Set<Long> failedSecurityIds = new LinkedHashSet<>();
    private volatile boolean pauseRequested;
    private volatile boolean paused;
    private volatile int cursor;
    private volatile int totalCount;
    private volatile int processedCount;
    private volatile int successCount;
    private volatile int failedCount;
    private volatile int updatedCount;
    private volatile int historyRowCount;
    private volatile String currentSymbol;
    private volatile String message = "尚未执行官方资料补全";
    private volatile String lastError;
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;

    public synchronized boolean startIncompleteAsync() {
        if (running.get()) return false;
        Set<Long> covered = new HashSet<>(historyDao.selectCninfoCoveredSecurityIds());
        List<QuantSecurityEntity> securities = securityDao.selectListedSecurities("STOCK").stream()
                .filter(item -> needsEnrichment(item, covered))
                .collect(Collectors.toList());
        resetQueue(securities);
        if (queue.isEmpty()) {
            message = "当前上市股票的上市日期和巨潮行业资料均已覆盖";
            finishTime = LocalDateTime.now();
            return true;
        }
        submit(false);
        return true;
    }

    public synchronized boolean pause() {
        if (!running.get()) return false;
        pauseRequested = true;
        message = "正在完成当前标的，随后暂停";
        return true;
    }

    public synchronized boolean resumeAsync() {
        if (running.get() || !paused || cursor >= queue.size()) return false;
        submit(true);
        return true;
    }

    public synchronized boolean retryFailedAsync() {
        if (running.get() || failedSecurityIds.isEmpty()) return false;
        Set<Long> ids = new LinkedHashSet<>(failedSecurityIds);
        List<QuantSecurityEntity> securities = securityDao.selectListedSecurities("STOCK").stream()
                .filter(item -> ids.contains(item.getSecurityId()))
                .collect(Collectors.toList());
        resetQueue(securities);
        submit(false);
        return true;
    }

    public QuantSecurityEnrichmentStatusVO getStatus() {
        QuantSecurityEnrichmentStatusVO result = new QuantSecurityEnrichmentStatusVO();
        result.setRunning(running.get());
        result.setPaused(paused);
        result.setCanResume(paused && cursor < queue.size());
        result.setCanRetry(!running.get() && !failedSecurityIds.isEmpty());
        result.setTotalCount(totalCount);
        result.setProcessedCount(processedCount);
        result.setSuccessCount(successCount);
        result.setFailedCount(failedCount);
        result.setUpdatedCount(updatedCount);
        result.setHistoryRowCount(historyRowCount);
        result.setCurrentSymbol(currentSymbol);
        result.setMessage(message);
        result.setLastError(lastError);
        result.setStartTime(startTime);
        result.setFinishTime(finishTime);
        return result;
    }

    private void resetQueue(List<QuantSecurityEntity> securities) {
        queue.clear();
        queue.addAll(securities == null ? Collections.<QuantSecurityEntity>emptyList() : securities);
        failedSecurityIds.clear();
        cursor = 0;
        totalCount = queue.size();
        processedCount = 0;
        successCount = 0;
        failedCount = 0;
        updatedCount = 0;
        historyRowCount = 0;
        currentSymbol = null;
        lastError = null;
        paused = false;
        pauseRequested = false;
        startTime = LocalDateTime.now();
        finishTime = null;
    }

    private void submit(boolean resuming) {
        if (!running.compareAndSet(false, true)) {
            throw new BusinessException("官方资料补全任务正在执行");
        }
        pauseRequested = false;
        paused = false;
        finishTime = null;
        message = resuming ? "官方资料补全任务已继续" : "官方资料补全任务已启动";
        executor.submit(this::execute);
    }

    private void execute() {
        try {
            while (cursor < queue.size() && !pauseRequested) {
                QuantSecurityEntity security = queue.get(cursor);
                currentSymbol = security.getSymbol();
                message = "正在补全 " + currentSymbol + " 的上市资料和行业历史";
                try {
                    ProcessResult result = processOne(security);
                    successCount++;
                    if (result.updated) updatedCount++;
                    historyRowCount += result.historyRows;
                    failedSecurityIds.remove(security.getSecurityId());
                } catch (RuntimeException exception) {
                    failedCount++;
                    failedSecurityIds.add(security.getSecurityId());
                    lastError = StringUtils.abbreviate(
                            StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 500);
                    log.warn("巨潮官方资料补全失败 {}：{}", security.getSymbol(), lastError);
                } finally {
                    cursor++;
                    processedCount++;
                }
            }
            if (pauseRequested && cursor < queue.size()) {
                paused = true;
                message = "任务已暂停，已处理" + processedCount + "/" + totalCount + "，可继续执行";
            } else {
                try {
                    historyDao.rebuildAllEffectiveRanges();
                    message = "官方资料补全完成：成功" + successCount + "，失败" + failedCount
                            + "，更新主数据" + updatedCount + "，写入行业历史" + historyRowCount + "条";
                } catch (RuntimeException exception) {
                    lastError = StringUtils.abbreviate(
                            StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 500);
                    message = "官方资料已写入，但行业有效期重建失败，请修复数据库后重新开始补全";
                    log.error("重建巨潮行业有效期失败：{}", lastError, exception);
                }
            }
        } finally {
            currentSymbol = null;
            finishTime = LocalDateTime.now();
            running.set(false);
        }
    }

    private ProcessResult processOne(QuantSecurityEntity security) {
        QuantSecurityEnrichmentDTO remote =
                akshareSecurityDataClient.getSecurityEnrichment(security.getSymbol(), true);
        if (remote == null || !"CNInfo".equalsIgnoreCase(remote.getProvider())) {
            throw new BusinessException("巨潮资料返回格式无效");
        }
        boolean protectedIndustry = isProtectedIndustry(security);
        boolean changed = false;
        if (remote.getListingDate() != null && !Objects.equals(security.getListingDate(), remote.getListingDate())) {
            security.setListingDate(remote.getListingDate());
            changed = true;
        }
        if (StringUtils.isBlank(security.getSecurityName()) && StringUtils.isNotBlank(remote.getName())) {
            security.setSecurityName(remote.getName().trim());
            changed = true;
        }
        if (!protectedIndustry && isValidIndustry(remote.getIndustryName())) {
            changed |= !Objects.equals(StringUtils.trimToNull(security.getIndustryCode()),
                    StringUtils.trimToNull(remote.getIndustryCode()));
            changed |= !Objects.equals(StringUtils.trimToNull(security.getIndustryName()),
                    StringUtils.trimToNull(remote.getIndustryName()));
            changed |= !"CNINFO".equalsIgnoreCase(security.getIndustrySource());
            security.setIndustryCode(StringUtils.trimToNull(remote.getIndustryCode()));
            security.setIndustryName(remote.getIndustryName().trim());
            security.setIndustrySource("CNINFO");
            security.setIndustryUpdateTime(LocalDateTime.now());
        }
        boolean complete = security.getListingDate() != null && isValidIndustry(security.getIndustryName());
        security.setMasterDataStatus(complete ? "AVAILABLE" : "PARTIAL");
        security.setMasterDataMessage(complete
                ? "交易所基础资料和巨潮统一行业已覆盖"
                : "官方资料已同步，仍有上市日期或行业字段待补齐");
        security.setMasterDataUpdateTime(LocalDateTime.now());
        security.setUpdateTime(LocalDateTime.now());

        List<QuantSecurityIndustryHistoryEntity> rows = buildHistoryRows(security, remote);
        new TransactionTemplate(transactionManager).execute(status -> {
            securityDao.updateById(security);
            if (!rows.isEmpty()) historyDao.upsertHistoricalBatch(rows);
            return null;
        });
        return new ProcessResult(changed, rows.size());
    }

    List<QuantSecurityIndustryHistoryEntity> buildHistoryRows(
            QuantSecurityEntity security, QuantSecurityEnrichmentDTO remote) {
        List<QuantSecurityIndustryHistoryEntity> result = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        List<QuantSecurityEnrichmentDTO.IndustryHistoryItem> history =
                remote.getHistoryItems() == null ? Collections.emptyList() : remote.getHistoryItems();
        for (QuantSecurityEnrichmentDTO.IndustryHistoryItem item : history) {
            if (item == null || item.getEffectiveStartDate() == null
                    || !isValidIndustry(item.getIndustryName())) continue;
            result.add(historyEntity(security.getSecurityId(), item.getEffectiveStartDate(),
                    item.getIndustryCode(), item.getIndustryName(), item.getClassification(), now));
        }
        if (result.isEmpty() && isValidIndustry(remote.getIndustryName())) {
            LocalDate effectiveDate = remote.getSourceUpdateDate() == null
                    ? LocalDate.now() : remote.getSourceUpdateDate();
            result.add(historyEntity(security.getSecurityId(), effectiveDate,
                    remote.getIndustryCode(), remote.getIndustryName(), remote.getClassification(), now));
        }
        return result;
    }

    private QuantSecurityIndustryHistoryEntity historyEntity(
            Long securityId, LocalDate effectiveDate, String industryCode,
            String industryName, String classification, LocalDateTime now) {
        QuantSecurityIndustryHistoryEntity entity = new QuantSecurityIndustryHistoryEntity();
        entity.setSecurityId(securityId);
        entity.setEffectiveStartDate(effectiveDate);
        entity.setIndustryCode(StringUtils.trimToNull(industryCode));
        entity.setIndustryName(industryName.trim());
        entity.setClassification(StringUtils.abbreviate(
                StringUtils.defaultIfBlank(classification, "巨潮资讯行业分类"), 100));
        entity.setIndustrySource("CNINFO");
        entity.setSourceUpdateDate(effectiveDate);
        entity.setReliableFlag(true);
        entity.setIndustryNote("巨潮资讯上市公司行业分类变动，按披露生效日期记录");
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        return entity;
    }

    boolean needsEnrichment(QuantSecurityEntity security, Set<Long> covered) {
        if (security == null || security.getSecurityId() == null) return false;
        return security.getListingDate() == null
                || !covered.contains(security.getSecurityId())
                || !isProtectedIndustry(security) && !"CNINFO".equalsIgnoreCase(security.getIndustrySource());
    }

    private boolean isProtectedIndustry(QuantSecurityEntity security) {
        return security != null && ("MANUAL".equalsIgnoreCase(security.getIndustrySource())
                || "ZHITU".equalsIgnoreCase(security.getIndustrySource()));
    }

    private boolean isValidIndustry(String industryName) {
        String value = StringUtils.trimToEmpty(industryName);
        return StringUtils.isNotBlank(value) && !Arrays.asList(
                "其他", "其它", "未知", "待补充", "行业待补充", "未分类", "暂无"
        ).contains(value);
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    private static class ProcessResult {
        private final boolean updated;
        private final int historyRows;

        private ProcessResult(boolean updated, int historyRows) {
            this.updated = updated;
            this.historyRows = historyRows;
        }
    }
}
