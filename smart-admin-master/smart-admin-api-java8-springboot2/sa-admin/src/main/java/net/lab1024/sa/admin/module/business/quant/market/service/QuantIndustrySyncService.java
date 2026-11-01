package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityIndustryHistoryDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantIndustryItemDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantIndustrySnapshotDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityIndustryHistoryEntity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.annotation.Resource;
import javax.annotation.PreDestroy;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/** 独立同步免费行业快照；质量未达标时不触碰当前主数据和历史表。 */
@Slf4j
@Service
public class QuantIndustrySyncService {

    static final double MIN_COVERAGE_RATE = 0.90D;
    static final double MIN_SINA_COVERAGE_RATE = 0.40D;
    static final int MIN_INDUSTRY_COUNT = 20;
    static final int MAX_SNAPSHOT_AGE_DAYS = 45;

    @Resource
    private AkshareSecurityDataClient akshareSecurityDataClient;
    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantSecurityIndustryHistoryDao historyDao;
    @Resource
    private PlatformTransactionManager transactionManager;

    private final AtomicBoolean currentSyncRunning = new AtomicBoolean(false);
    private final ExecutorService currentSyncExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-current-industry-sync");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean currentSyncSuccess;
    private volatile String currentSyncMessage = "尚未执行当前行业同步";
    private volatile LocalDateTime currentSyncStartTime;
    private volatile LocalDateTime currentSyncFinishTime;

    public synchronized String syncCurrentSnapshot(boolean forceRefresh) {
        QuantIndustrySnapshotDTO snapshot = akshareSecurityDataClient.getIndustrySnapshot(forceRefresh);
        List<QuantSecurityEntity> securities = securityDao.selectListedSecurities("STOCK");
        Validation validation = validate(snapshot, securities, LocalDate.now());
        int[] counters = new int[3];
        new TransactionTemplate(transactionManager).execute(status -> {
            applySnapshot(snapshot, securities, validation, counters);
            return null;
        });
        return "行业快照同步完成：来源" + snapshot.getProvider()
                + "，分类“" + StringUtils.defaultIfBlank(snapshot.getClassification(), "未标明") + "”"
                + "，覆盖" + counters[0] + "/" + securities.size()
                + "（" + String.format(Locale.ROOT, "%.2f", validation.coverageRate * 100D) + "%）"
                + "，行业" + validation.industryCount + "类，主表更新" + counters[1]
                + "条，历史新增/切换" + counters[2] + "条。";
    }

    public boolean startCurrentSyncAsync() {
        if (!currentSyncRunning.compareAndSet(false, true)) return false;
        currentSyncSuccess = false;
        currentSyncMessage = "当前行业同步任务已启动";
        currentSyncStartTime = LocalDateTime.now();
        currentSyncFinishTime = null;
        currentSyncExecutor.submit(() -> {
            try {
                currentSyncMessage = syncCurrentSnapshot(true);
                currentSyncSuccess = true;
            } catch (RuntimeException exception) {
                currentSyncMessage = "当前行业同步失败：" + StringUtils.abbreviate(
                        StringUtils.defaultIfBlank(exception.getMessage(), exception.getClass().getSimpleName()), 800);
                log.warn("当前行业后台同步失败", exception);
            } finally {
                currentSyncFinishTime = LocalDateTime.now();
                currentSyncRunning.set(false);
            }
        });
        return true;
    }

    public CurrentSyncStatus getCurrentSyncStatus() {
        CurrentSyncStatus status = new CurrentSyncStatus();
        status.setRunning(currentSyncRunning.get());
        status.setSuccess(currentSyncSuccess);
        status.setMessage(currentSyncMessage);
        status.setStartTime(currentSyncStartTime);
        status.setFinishTime(currentSyncFinishTime);
        return status;
    }

    @PreDestroy
    public void shutdownCurrentSyncExecutor() {
        currentSyncExecutor.shutdownNow();
    }

    /** 回填某个历史观察日的行业快照；只写历史表，不修改当前主数据。 */
    public HistoricalSyncResult syncHistoricalSnapshot(LocalDate requestedDate, boolean forceRefresh) {
        if (requestedDate == null || !requestedDate.isBefore(LocalDate.now())) {
            throw new BusinessException("历史行业日期必须早于今天");
        }
        QuantIndustrySnapshotDTO snapshot = akshareSecurityDataClient.getIndustrySnapshot(requestedDate, forceRefresh);
        if (snapshot == null || !"BaoStock".equalsIgnoreCase(snapshot.getProvider())) {
            throw new BusinessException("历史行业回填只接受BaoStock快照");
        }
        if (!requestedDate.equals(snapshot.getSnapshotDate())) {
            throw new BusinessException("历史行业快照日期与请求日期不一致：" + snapshot.getSnapshotDate());
        }
        List<QuantSecurityEntity> securities = securityDao.selectHistoricalIndustryUniverse(requestedDate);
        Validation validation = validate(snapshot, securities, requestedDate);
        List<QuantSecurityIndustryHistoryEntity> rows = buildHistoricalRows(
                snapshot, validation, requestedDate, LocalDateTime.now());
        new TransactionTemplate(transactionManager).execute(status -> {
            for (int start = 0; start < rows.size(); start += 500) {
                historyDao.upsertHistoricalBatch(rows.subList(start, Math.min(start + 500, rows.size())));
            }
            historyDao.rebuildAllEffectiveRanges();
            return null;
        });
        HistoricalSyncResult result = new HistoricalSyncResult();
        result.setRequestedDate(requestedDate);
        result.setProvider(snapshot.getProvider());
        result.setUniverseCount(securities.size());
        result.setMatchedCount(validation.matched.size());
        result.setCoverageRate(validation.coverageRate);
        result.setIndustryCount(validation.industryCount);
        result.setWrittenCount(rows.size());
        return result;
    }

    List<QuantSecurityIndustryHistoryEntity> buildHistoricalRows(
            QuantIndustrySnapshotDTO snapshot, Validation validation,
            LocalDate requestedDate, LocalDateTime now) {
        List<QuantSecurityIndustryHistoryEntity> result = new ArrayList<>();
        String classification = StringUtils.defaultIfBlank(snapshot.getClassification(), "未标明");
        for (Map.Entry<Long, QuantIndustryItemDTO> entry : validation.matched.entrySet()) {
            QuantIndustryItemDTO item = entry.getValue();
            QuantSecurityIndustryHistoryEntity entity = new QuantSecurityIndustryHistoryEntity();
            entity.setSecurityId(entry.getKey());
            entity.setEffectiveStartDate(requestedDate);
            entity.setIndustryCode(StringUtils.trimToNull(item.getIndustryCode()));
            entity.setIndustryName(StringUtils.trimToNull(item.getIndustryName()));
            entity.setClassification(StringUtils.abbreviate(
                    StringUtils.defaultIfBlank(item.getClassification(), classification), 100));
            entity.setIndustrySource("BAOSTOCK");
            entity.setSourceUpdateDate(item.getSourceUpdateDate());
            entity.setReliableFlag(true);
            entity.setIndustryNote(StringUtils.abbreviate(
                    "BaoStock历史行业观察日" + requestedDate + "；" + StringUtils.defaultString(snapshot.getSource()), 500));
            entity.setCreateTime(now);
            entity.setUpdateTime(now);
            result.add(entity);
        }
        return result;
    }

    Validation validate(QuantIndustrySnapshotDTO snapshot, List<QuantSecurityEntity> securities,
                        LocalDate observationDate) {
        if (snapshot == null || StringUtils.isBlank(snapshot.getProvider())) {
            throw new BusinessException("行业数据源未返回有效快照");
        }
        if (!"BaoStock".equalsIgnoreCase(snapshot.getProvider())
                && !"Eastmoney".equalsIgnoreCase(snapshot.getProvider())
                && !"Sina".equalsIgnoreCase(snapshot.getProvider())) {
            throw new BusinessException("不支持的行业数据源：" + snapshot.getProvider());
        }
        if (securities == null || securities.isEmpty()) throw new BusinessException("本地没有上市股票，无法校验行业覆盖率");
        Map<String, QuantIndustryItemDTO> remote = new LinkedHashMap<>();
        for (QuantIndustryItemDTO item : snapshot.getItems() == null ? Collections.<QuantIndustryItemDTO>emptyList() : snapshot.getItems()) {
            if (item == null || StringUtils.isBlank(item.getSymbol()) || StringUtils.isBlank(item.getIndustryName())) continue;
            remote.merge(item.getSymbol().trim().toUpperCase(Locale.ROOT), item, (left, right) ->
                    newer(right.getSourceUpdateDate(), left.getSourceUpdateDate()) ? right : left);
        }
        Map<Long, QuantIndustryItemDTO> matched = new LinkedHashMap<>();
        for (QuantSecurityEntity security : securities) {
            QuantIndustryItemDTO item = remote.get(StringUtils.upperCase(StringUtils.trimToEmpty(security.getSymbol())));
            if (item != null && security.getSecurityId() != null) matched.put(security.getSecurityId(), item);
        }
        double coverage = matched.size() * 1D / securities.size();
        Set<String> industries = matched.values().stream().map(QuantIndustryItemDTO::getIndustryName)
                .filter(StringUtils::isNotBlank).map(String::trim).collect(Collectors.toSet());
        double minimumCoverage = "Sina".equalsIgnoreCase(snapshot.getProvider())
                ? MIN_SINA_COVERAGE_RATE : MIN_COVERAGE_RATE;
        if (coverage < minimumCoverage) {
            throw new BusinessException("行业快照覆盖率仅" + String.format(Locale.ROOT, "%.2f", coverage * 100D)
                    + "%（" + matched.size() + "/" + securities.size() + "），低于"
                    + String.format(Locale.ROOT, "%.0f", minimumCoverage * 100D) + "%，已拒绝写库");
        }
        if (industries.size() < MIN_INDUSTRY_COUNT) {
            throw new BusinessException("行业快照仅" + industries.size() + "类，低于20类，已拒绝写库");
        }
        LocalDate snapshotDate = snapshot.getSnapshotDate();
        if (snapshotDate == null || snapshotDate.isAfter(observationDate)
                || ChronoUnit.DAYS.between(snapshotDate, observationDate) > MAX_SNAPSHOT_AGE_DAYS) {
            throw new BusinessException("行业快照日期无效或超过45天：" + snapshotDate);
        }
        Validation result = new Validation();
        result.matched = matched;
        result.coverageRate = coverage;
        result.industryCount = industries.size();
        return result;
    }

    private void applySnapshot(QuantIndustrySnapshotDTO snapshot, List<QuantSecurityEntity> securities,
                               Validation validation, int[] counters) {
        Map<Long, QuantSecurityIndustryHistoryEntity> currentHistory = historyDao.selectOpenCurrent().stream()
                .collect(Collectors.toMap(QuantSecurityIndustryHistoryEntity::getSecurityId, item -> item,
                        (left, right) -> left, LinkedHashMap::new));
        String provider = StringUtils.upperCase(snapshot.getProvider());
        boolean sinaFallback = "SINA".equals(provider);
        LocalDate observationDate = LocalDate.now();
        for (QuantSecurityEntity security : securities) {
            QuantIndustryItemDTO remote = validation.matched.get(security.getSecurityId());
            if (remote == null) continue;
            if (sinaFallback && isValidIndustry(security.getIndustryName())) continue;
            counters[0]++;
            boolean protectedSource = isProtectedIndustry(
                    security.getIndustryName(), security.getIndustrySource());
            String industryCode = protectedSource ? security.getIndustryCode() : remote.getIndustryCode();
            String industryName = protectedSource ? security.getIndustryName() : remote.getIndustryName();
            String source = protectedSource ? StringUtils.upperCase(security.getIndustrySource()) : provider;
            String classification = protectedSource ? "人工/知兔维护" : remote.getClassification();
            LocalDate sourceUpdateDate = protectedSource ? observationDate : remote.getSourceUpdateDate();
            if (!protectedSource) {
                int updated = securityDao.updateIndustryFromSnapshot(security.getSecurityId(), industryCode,
                        industryName, source);
                counters[1] += updated;
            }
            if (recordHistory(currentHistory.get(security.getSecurityId()), security.getSecurityId(),
                    observationDate, industryCode, industryName, classification, source,
                    sourceUpdateDate, protectedSource ? "保留高优先级行业来源" : snapshot.getSource())) {
                counters[2]++;
            }
        }
    }

    private boolean isValidIndustry(String industryName) {
        String normalized = StringUtils.trimToEmpty(industryName);
        return StringUtils.isNotBlank(normalized)
                && !java.util.Arrays.asList(
                "其他", "其它", "未知", "待补充", "行业待补充", "未分类", "暂无"
        ).contains(normalized);
    }

    boolean isProtectedIndustry(String industryName, String industrySource) {
        return isValidIndustry(industryName)
                && ("MANUAL".equalsIgnoreCase(industrySource)
                || "ZHITU".equalsIgnoreCase(industrySource));
    }

    private boolean recordHistory(QuantSecurityIndustryHistoryEntity latest, Long securityId,
                                  LocalDate observationDate, String industryCode, String industryName,
                                  String classification, String source, LocalDate sourceUpdateDate,
                                  String note) {
        if (latest != null && Objects.equals(latest.getEffectiveStartDate(), observationDate)) {
            apply(latest, industryCode, industryName, classification, source, sourceUpdateDate, note);
            historyDao.updateById(latest);
            return false;
        }
        if (latest != null && sameIndustry(latest, industryCode, industryName, classification, source)) {
            latest.setSourceUpdateDate(sourceUpdateDate);
            latest.setReliableFlag(true);
            latest.setIndustryNote(StringUtils.abbreviate(note, 500));
            latest.setUpdateTime(LocalDateTime.now());
            historyDao.updateById(latest);
            return false;
        }
        if (latest != null && latest.getEffectiveStartDate() != null
                && latest.getEffectiveStartDate().isBefore(observationDate)) {
            historyDao.update(null, new LambdaUpdateWrapper<QuantSecurityIndustryHistoryEntity>()
                    .eq(QuantSecurityIndustryHistoryEntity::getIndustryHistoryId, latest.getIndustryHistoryId())
                    .set(QuantSecurityIndustryHistoryEntity::getEffectiveEndDate, observationDate.minusDays(1))
                    .set(QuantSecurityIndustryHistoryEntity::getUpdateTime, LocalDateTime.now()));
        }
        QuantSecurityIndustryHistoryEntity entity = new QuantSecurityIndustryHistoryEntity();
        entity.setSecurityId(securityId);
        entity.setEffectiveStartDate(observationDate);
        apply(entity, industryCode, industryName, classification, source, sourceUpdateDate, note);
        entity.setCreateTime(LocalDateTime.now());
        historyDao.insert(entity);
        return true;
    }

    private void apply(QuantSecurityIndustryHistoryEntity target, String industryCode, String industryName,
                       String classification, String source, LocalDate sourceUpdateDate, String note) {
        target.setIndustryCode(StringUtils.trimToNull(industryCode));
        target.setIndustryName(StringUtils.trimToNull(industryName));
        target.setClassification(StringUtils.abbreviate(StringUtils.defaultIfBlank(classification, "未标明"), 100));
        target.setIndustrySource(StringUtils.abbreviate(StringUtils.defaultIfBlank(source, "UNKNOWN"), 32));
        target.setSourceUpdateDate(sourceUpdateDate);
        target.setReliableFlag(true);
        target.setIndustryNote(StringUtils.abbreviate(note, 500));
        target.setUpdateTime(LocalDateTime.now());
    }

    private boolean sameIndustry(QuantSecurityIndustryHistoryEntity latest, String industryCode,
                                 String industryName, String classification, String source) {
        return Objects.equals(StringUtils.trimToNull(latest.getIndustryCode()), StringUtils.trimToNull(industryCode))
                && Objects.equals(StringUtils.trimToNull(latest.getIndustryName()), StringUtils.trimToNull(industryName))
                && Objects.equals(StringUtils.trimToNull(latest.getClassification()), StringUtils.trimToNull(classification))
                && Objects.equals(StringUtils.upperCase(StringUtils.trimToEmpty(latest.getIndustrySource())),
                StringUtils.upperCase(StringUtils.trimToEmpty(source)));
    }

    private boolean newer(LocalDate candidate, LocalDate existing) {
        return candidate != null && (existing == null || candidate.isAfter(existing));
    }

    @Data
    static class Validation {
        private Map<Long, QuantIndustryItemDTO> matched;
        private double coverageRate;
        private int industryCount;
    }

    @Data
    public static class HistoricalSyncResult {
        private LocalDate requestedDate;
        private String provider;
        private int universeCount;
        private int matchedCount;
        private double coverageRate;
        private int industryCount;
        private int writtenCount;
    }

    @Data
    public static class CurrentSyncStatus {
        private boolean running;
        private boolean success;
        private String message;
        private LocalDateTime startTime;
        private LocalDateTime finishTime;
    }
}
