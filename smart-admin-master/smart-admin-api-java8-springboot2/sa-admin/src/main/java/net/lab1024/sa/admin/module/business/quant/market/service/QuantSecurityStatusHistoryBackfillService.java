package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityStatusHistoryDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantSecurityStatusHistoryBatchDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowInstrumentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityStatusHistoryEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityStatusBackfillStatusVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantSecurityStatusHistoryCoverageVO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/** 使用BaoStock及沪深交易所官方证据补齐历史证券状态；重复启动同一区间会跳过已覆盖股票。 */
@Slf4j
@Service
public class QuantSecurityStatusHistoryBackfillService {

    static final int REQUEST_BATCH_SIZE = 20;
    static final int OFFICIAL_EXIT_QUERY_BATCH_SIZE = 500;
    static final int MAX_CONSECUTIVE_INFRASTRUCTURE_FAILURES = 3;
    static final int MAX_BOUNDARY_EXTENSION_DAYS = 31;

    @Resource private AkshareSecurityDataClient akshareSecurityDataClient;
    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantSecurityStatusHistoryDao historyDao;
    @Resource private QuantSecurityStatusHistoryService statusHistoryService;
    @Resource private PlatformTransactionManager transactionManager;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "quant-security-status-history-backfill");
        thread.setDaemon(true);
        return thread;
    });
    private final Set<String> failedSymbols = new LinkedHashSet<>();
    private volatile boolean running;
    private volatile boolean pauseRequested;
    private volatile boolean paused;
    private volatile LocalDate rangeStart;
    private volatile LocalDate rangeEnd;
    private volatile int totalCount;
    private volatile int processedCount;
    private volatile int successCount;
    private volatile int failedCount;
    private volatile int baostockSuccessCount;
    private volatile int szseSuccessCount;
    private volatile int sseSuccessCount;
    private volatile int fallbackUnsupportedMarketCount;
    private volatile int officialExitCount;
    private volatile int skippedCoveredCount;
    private volatile int writtenRows;
    private volatile int consecutiveInfrastructureFailures;
    private volatile BigDecimal coveragePct = BigDecimal.ZERO;
    private volatile String currentSymbol;
    private volatile String lastError;
    private volatile String message = "尚未执行历史ST状态回填";
    private volatile LocalDateTime startTime;
    private volatile LocalDateTime finishTime;

    public synchronized boolean startAsync(LocalDate start, LocalDate end, boolean retryFailedOnly) {
        validateRange(start, end, LocalDate.now());
        if (running) return false;
        int retiredLegacyDuplicates = securityDao.retireLegacyBseMarketDuplicates();
        if (retiredLegacyDuplicates > 0) {
            log.warn("历史状态回填已退出{}条错误标记为沪市的920xxx北交所重复记录", retiredLegacyDuplicates);
        }
        List<QuantSecurityEntity> universe = securityDao.selectHistoricalValidationUniverse(
                "STOCK", start, end, "forward");
        if (universe == null || universe.isEmpty()) {
            throw new BusinessException("所选区间没有本地股票日K，无法回填历史状态");
        }
        List<QuantSecurityEntity> candidates;
        if (retryFailedOnly) {
            Set<String> retrySymbols = new LinkedHashSet<>(failedSymbols);
            if (retrySymbols.isEmpty() || !start.equals(rangeStart) || !end.equals(rangeEnd)) {
                throw new BusinessException("当前没有同一区间的失败股票可重试");
            }
            candidates = universe.stream().filter(item -> retrySymbols.contains(item.getSymbol()))
                    .collect(Collectors.toList());
        } else {
            candidates = statusHistoryService.filterNotFullyCovered(universe, start, end);
        }
        candidates = prioritizeFallbackCoverage(candidates);
        running = true;
        pauseRequested = false;
        paused = false;
        rangeStart = start;
        rangeEnd = end;
        totalCount = candidates.size();
        processedCount = 0;
        successCount = 0;
        failedCount = 0;
        baostockSuccessCount = 0;
        szseSuccessCount = 0;
        sseSuccessCount = 0;
        fallbackUnsupportedMarketCount = 0;
        officialExitCount = 0;
        skippedCoveredCount = Math.max(0, universe.size() - candidates.size());
        writtenRows = 0;
        consecutiveInfrastructureFailures = 0;
        coveragePct = BigDecimal.valueOf(skippedCoveredCount).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(universe.size()), 2, java.math.RoundingMode.HALF_UP);
        currentSymbol = null;
        lastError = null;
        if (retryFailedOnly) failedSymbols.removeAll(
                candidates.stream().map(QuantSecurityEntity::getSymbol).collect(Collectors.toSet()));
        else failedSymbols.clear();
        message = candidates.isEmpty() ? "所选区间已完整覆盖，无需回填" : "历史ST状态回填任务已启动";
        startTime = LocalDateTime.now();
        finishTime = null;
        if (candidates.isEmpty()) {
            running = false;
            finishTime = LocalDateTime.now();
            coveragePct = statusHistoryService.coverage(start, end).getCoveragePct();
            return true;
        }
        final List<QuantSecurityEntity> executionCandidates = candidates;
        executor.submit(() -> execute(executionCandidates));
        return true;
    }

    public synchronized boolean pause() {
        if (!running) return false;
        pauseRequested = true;
        message = "已提交暂停请求，将在当前20只股票完成后暂停";
        return true;
    }

    public QuantSecurityStatusBackfillStatusVO getStatus() {
        QuantSecurityStatusBackfillStatusVO result = new QuantSecurityStatusBackfillStatusVO();
        result.setRunning(running);
        result.setPauseRequested(pauseRequested);
        result.setPaused(paused);
        result.setCanResume(!running && paused && rangeStart != null && rangeEnd != null);
        result.setCanRetry(!running && !failedSymbols.isEmpty());
        result.setRangeStart(rangeStart);
        result.setRangeEnd(rangeEnd);
        result.setTotalCount(totalCount);
        result.setProcessedCount(processedCount);
        result.setSuccessCount(successCount);
        result.setFailedCount(failedCount);
        result.setBaostockSuccessCount(baostockSuccessCount);
        result.setSzseSuccessCount(szseSuccessCount);
        result.setSseSuccessCount(sseSuccessCount);
        result.setFallbackUnsupportedMarketCount(fallbackUnsupportedMarketCount);
        result.setOfficialExitCount(officialExitCount);
        result.setSkippedCoveredCount(skippedCoveredCount);
        result.setWrittenRows(writtenRows);
        result.setProgressPct(totalCount == 0 ? 0 : (int) Math.round(processedCount * 100D / totalCount));
        result.setConsecutiveInfrastructureFailures(consecutiveInfrastructureFailures);
        result.setCoveragePct(coveragePct);
        result.setCurrentSymbol(currentSymbol);
        result.setLastError(lastError);
        result.setMessage(message);
        result.setStartTime(startTime);
        result.setFinishTime(finishTime);
        return result;
    }

    private void execute(List<QuantSecurityEntity> candidates) {
        boolean infrastructurePaused = false;
        boolean preflightFailed = false;
        try {
            Map<String, TickFlowInstrumentDTO> officialExits = loadOfficialExitStatuses();
            officialExitCount += recordOfficialExitStatuses(
                    loadOfficialExitSecurities(officialExits), officialExits);
            List<QuantSecurityEntity> remaining = statusHistoryService.filterNotFullyCovered(
                    candidates, rangeStart, rangeEnd);
            if (remaining != null) {
                int newlyCovered = Math.max(0, candidates.size() - remaining.size());
                skippedCoveredCount += newlyCovered;
                candidates = prioritizeFallbackCoverage(remaining);
                totalCount = candidates.size();
            }
            if (!pauseRequested && !candidates.isEmpty()) {
                QuantSecurityEntity probe = candidates.get(0);
                currentSymbol = probe.getSymbol();
                message = "正在检测历史状态数据源：" + probe.getSymbol();
                try {
                    processBatch(Collections.singletonList(probe), officialExits);
                    consecutiveInfrastructureFailures = 0;
                } catch (RuntimeException exception) {
                    consecutiveInfrastructureFailures = 1;
                    lastError = safeMessage(exception);
                    markFailed(probe.getSymbol());
                    processedCount++;
                    infrastructurePaused = true;
                    preflightFailed = true;
                    log.warn("历史ST状态数据源连通检测失败：{}", lastError);
                }
            }
            for (int from = 1; !infrastructurePaused && from < candidates.size(); from += REQUEST_BATCH_SIZE) {
                if (pauseRequested) break;
                List<QuantSecurityEntity> batch = candidates.subList(
                        from, Math.min(from + REQUEST_BATCH_SIZE, candidates.size()));
                currentSymbol = batch.get(0).getSymbol();
                message = "正在读取可靠历史ST状态：" + (from + 1) + "-" + (from + batch.size())
                        + "/" + candidates.size();
                try {
                    processBatch(batch, officialExits);
                    consecutiveInfrastructureFailures = 0;
                } catch (RuntimeException exception) {
                    consecutiveInfrastructureFailures++;
                    lastError = safeMessage(exception);
                    for (QuantSecurityEntity security : batch) markFailed(security.getSymbol());
                    processedCount += batch.size();
                    log.warn("历史ST状态第{}批读取失败：{}", from / REQUEST_BATCH_SIZE + 1, lastError);
                    if (consecutiveInfrastructureFailures >= MAX_CONSECUTIVE_INFRASTRUCTURE_FAILURES) {
                        infrastructurePaused = true;
                        break;
                    }
                }
            }
            paused = pauseRequested || infrastructurePaused;
            try {
                QuantSecurityStatusHistoryCoverageVO coverage = statusHistoryService.coverage(rangeStart, rangeEnd);
                coveragePct = coverage.getCoveragePct();
            } catch (RuntimeException exception) {
                paused = true;
                lastError = "覆盖率复核失败：" + safeMessage(exception);
                log.warn("历史ST状态回填覆盖率复核失败：{}", lastError);
            }
            message = infrastructurePaused
                    ? preflightFailed
                    ? "历史状态数据源连通检测失败，任务已暂停且未继续处理后续股票；修复服务后可继续"
                    : "数据服务连续3批不可用，任务已暂停；修复服务后可继续"
                    : paused && StringUtils.startsWith(lastError, "覆盖率复核失败")
                    ? "历史状态已写入，但覆盖率复核失败；数据库恢复后可继续检查"
                    : pauseRequested
                    ? "历史ST状态回填已暂停，再次启动同一区间会跳过已覆盖股票"
                    : "历史ST状态回填完成：成功" + successCount + "只，失败" + failedCount
                    + "只，写入/更新" + writtenRows + "段，连续覆盖率" + coveragePct + "%"
                    + "（BaoStock " + baostockSuccessCount + "只，深交所 " + szseSuccessCount
                    + "只，上交所 " + sseSuccessCount + "只，北交所暂不覆盖 "
                    + fallbackUnsupportedMarketCount + "只）";
        } finally {
            running = false;
            pauseRequested = false;
            currentSymbol = null;
            finishTime = LocalDateTime.now();
        }
    }

    private void processBatch(List<QuantSecurityEntity> batch,
                              Map<String, TickFlowInstrumentDTO> officialExits) {
        Map<String, QuantSecurityEntity> securities = batch.stream().collect(Collectors.toMap(
                item -> StringUtils.upperCase(item.getSymbol()), item -> item,
                (left, right) -> left, LinkedHashMap::new));
        Map<String, LocalDate> symbolStartDates = new LinkedHashMap<>();
        Map<String, LocalDate> symbolEndDates = new LinkedHashMap<>();
        for (Map.Entry<String, QuantSecurityEntity> entry : securities.entrySet()) {
            LocalDate itemStart = effectiveStart(entry.getValue(), rangeStart);
            LocalDate itemEnd = effectiveEnd(entry.getKey(), itemStart, rangeEnd, officialExits);
            symbolStartDates.put(entry.getKey(), itemStart);
            symbolEndDates.put(entry.getKey(), itemEnd);
        }
        QuantSecurityStatusHistoryBatchDTO remote = akshareSecurityDataClient.getSecurityStatusHistories(
                new ArrayList<>(securities.keySet()), rangeStart, rangeEnd, true,
                symbolStartDates, symbolEndDates);
        if (remote == null || !("BaoStock".equalsIgnoreCase(remote.getProvider())
                || "EXCHANGE".equalsIgnoreCase(remote.getProvider())
                || "SZSE".equalsIgnoreCase(remote.getProvider())
                || "SSE".equalsIgnoreCase(remote.getProvider()))) {
            throw new BusinessException("历史状态回填只接受BaoStock或沪深交易所官方数据");
        }
        List<QuantSecurityStatusHistoryEntity> rows = new ArrayList<>();
        Set<String> returned = new LinkedHashSet<>();
        Set<String> successfulSymbols = new LinkedHashSet<>();
        Map<String, String> successfulProviders = new LinkedHashMap<>();
        for (QuantSecurityStatusHistoryBatchDTO.SecurityHistoryItem item :
                remote.getItems() == null ? Collections.<QuantSecurityStatusHistoryBatchDTO.SecurityHistoryItem>emptyList() : remote.getItems()) {
            String symbol = StringUtils.upperCase(StringUtils.trimToEmpty(item.getSymbol()));
            QuantSecurityEntity security = securities.get(symbol);
            if (security == null) continue;
            returned.add(symbol);
            if (StringUtils.isNotBlank(item.getError()) || item.getSegments() == null || item.getSegments().isEmpty()) {
                if ("EXCHANGE".equalsIgnoreCase(remote.getProvider())
                        && StringUtils.endsWithIgnoreCase(symbol, ".BJ")) {
                    fallbackUnsupportedMarketCount++;
                }
                markFailed(symbol);
                lastError = StringUtils.abbreviate(StringUtils.defaultIfBlank(item.getError(), "BaoStock未返回状态段"), 500);
                continue;
            }
            String provider = resolveProvider(remote.getProvider(), item.getProvider());
            LocalDate itemStart = symbolStartDates.get(symbol);
            LocalDate itemEnd = symbolEndDates.get(symbol);
            boolean officialExitBoundary = hasOfficialExitBoundary(symbol, itemEnd, officialExits);
            List<QuantSecurityStatusHistoryEntity> securityRows = buildRows(
                    security, item.getSegments(), itemStart, itemEnd, LocalDateTime.now(),
                    officialExitBoundary);
            applyProviderEvidence(securityRows, provider);
            if (securityRows.isEmpty()) {
                markFailed(symbol);
                lastError = "BaoStock状态段不在请求区间内：" + symbol;
                continue;
            }
            rows.addAll(securityRows);
            successfulSymbols.add(symbol);
            successfulProviders.put(symbol, provider);
        }
        for (String symbol : securities.keySet()) {
            if (!returned.contains(symbol)) markFailed(symbol);
        }
        if (!rows.isEmpty()) {
            new TransactionTemplate(transactionManager).execute(status -> {
                for (int from = 0; from < rows.size(); from += 500) {
                    historyDao.upsertHistoricalBatch(rows.subList(from, Math.min(from + 500, rows.size())));
                }
                return null;
            });
            writtenRows += rows.size();
            successCount += successfulSymbols.size();
            for (String provider : successfulProviders.values()) {
                if ("SZSE".equalsIgnoreCase(provider)) szseSuccessCount++;
                else if ("SSE".equalsIgnoreCase(provider)) sseSuccessCount++;
                else baostockSuccessCount++;
            }
            failedSymbols.removeAll(successfulSymbols);
        }
        processedCount += batch.size();
    }

    LocalDate effectiveStart(QuantSecurityEntity security, LocalDate start) {
        return security != null && security.getListingDate() != null
                && security.getListingDate().isAfter(start) ? security.getListingDate() : start;
    }

    LocalDate effectiveEnd(String symbol, LocalDate itemStart, LocalDate end,
                           Map<String, TickFlowInstrumentDTO> officialExits) {
        TickFlowInstrumentDTO exit = officialExits == null ? null
                : officialExits.get(StringUtils.upperCase(StringUtils.trimToEmpty(symbol)));
        if (exit == null || exit.getDelistingDate() == null || exit.getDelistingDate().isAfter(end)) {
            return end;
        }
        LocalDate beforeExit = exit.getDelistingDate().minusDays(1);
        return beforeExit.isBefore(itemStart) ? itemStart : beforeExit;
    }

    private boolean hasOfficialExitBoundary(String symbol, LocalDate itemEnd,
                                             Map<String, TickFlowInstrumentDTO> officialExits) {
        TickFlowInstrumentDTO exit = officialExits == null ? null
                : officialExits.get(StringUtils.upperCase(StringUtils.trimToEmpty(symbol)));
        return exit != null && exit.getDelistingDate() != null
                && exit.getDelistingDate().minusDays(1).equals(itemEnd);
    }

    List<QuantSecurityEntity> prioritizeFallbackCoverage(List<QuantSecurityEntity> candidates) {
        if (candidates == null || candidates.isEmpty()) return new ArrayList<>();
        List<QuantSecurityEntity> ordered = new ArrayList<>(candidates);
        ordered.sort(Comparator
                .comparingInt((QuantSecurityEntity item) -> exchangePriority(item.getSymbol()))
                .thenComparing(item -> StringUtils.defaultString(item.getSymbol())));
        return ordered;
    }

    private int exchangePriority(String symbol) {
        if (StringUtils.endsWithIgnoreCase(symbol, ".SZ")) return 0;
        if (StringUtils.endsWithIgnoreCase(symbol, ".SH")) return 1;
        return 2;
    }

    Map<String, TickFlowInstrumentDTO> loadOfficialExitStatuses() {
        try {
            List<TickFlowInstrumentDTO> instruments = akshareSecurityDataClient.getAllInstruments();
            if (instruments == null || instruments.isEmpty()) return Collections.emptyMap();
            return instruments.stream()
                    .filter(item -> item != null && StringUtils.isNotBlank(item.getSymbol())
                            && Boolean.FALSE.equals(item.getListedFlag()) && item.getDelistingDate() != null)
                    .collect(Collectors.toMap(
                            item -> StringUtils.upperCase(item.getSymbol()), item -> item,
                            (left, right) -> left, LinkedHashMap::new));
        } catch (RuntimeException exception) {
            log.warn("官方退市日期清单读取失败，本轮保留已完成的历史ST状态: {}", safeMessage(exception));
            return Collections.emptyMap();
        }
    }

    /**
     * 官方退出状态不依赖验证区间内是否有日K。早年已经退市的股票没有区间日K，
     * 但其官方退出日期仍可可靠证明整个验证区间内不可交易。
     */
    List<QuantSecurityEntity> loadOfficialExitSecurities(
            Map<String, TickFlowInstrumentDTO> officialExits) {
        if (officialExits == null || officialExits.isEmpty()) return Collections.emptyList();
        List<String> symbols = new ArrayList<>(officialExits.keySet());
        List<QuantSecurityEntity> securities = new ArrayList<>();
        for (int from = 0; from < symbols.size(); from += OFFICIAL_EXIT_QUERY_BATCH_SIZE) {
            List<String> batch = symbols.subList(
                    from, Math.min(from + OFFICIAL_EXIT_QUERY_BATCH_SIZE, symbols.size()));
            List<QuantSecurityEntity> matched = securityDao.selectList(
                    new LambdaQueryWrapper<QuantSecurityEntity>()
                            .eq(QuantSecurityEntity::getSecurityType, "STOCK")
                            .eq(QuantSecurityEntity::getDeletedFlag, false)
                            .in(QuantSecurityEntity::getSymbol, batch));
            if (matched != null) securities.addAll(matched);
        }
        return securities;
    }

    int recordOfficialExitStatuses(List<QuantSecurityEntity> securities,
                                   Map<String, TickFlowInstrumentDTO> officialExits) {
        if (securities == null || securities.isEmpty() || officialExits == null || officialExits.isEmpty()) return 0;
        int recorded = 0;
        for (QuantSecurityEntity security : securities) {
            if (security == null || StringUtils.isBlank(security.getSymbol())) continue;
            TickFlowInstrumentDTO exit = officialExits.get(StringUtils.upperCase(security.getSymbol()));
            if (exit == null) continue;
            try {
                statusHistoryService.recordExchangeExitStatus(
                        security, exit.getDelistingDate(), exit.getDelistingStatus());
                recorded++;
            } catch (RuntimeException exception) {
                log.warn("证券{}官方退市日期写入失败，不中断历史ST状态回填: {}",
                        security.getSymbol(), safeMessage(exception));
            }
        }
        return recorded;
    }

    List<QuantSecurityStatusHistoryEntity> buildRows(
            QuantSecurityEntity security,
            List<QuantSecurityStatusHistoryBatchDTO.StatusSegment> source,
            LocalDate start, LocalDate end, LocalDateTime now) {
        return buildRows(security, source, start, end, now, false);
    }

    List<QuantSecurityStatusHistoryEntity> buildRows(
            QuantSecurityEntity security,
            List<QuantSecurityStatusHistoryBatchDTO.StatusSegment> source,
            LocalDate start, LocalDate end, LocalDateTime now,
            boolean officialExitBoundary) {
        if (security == null || security.getSecurityId() == null || source == null) return Collections.emptyList();
        List<QuantSecurityStatusHistoryBatchDTO.StatusSegment> segments = source.stream()
                .filter(item -> item != null && item.getEffectiveStartDate() != null && item.getEffectiveEndDate() != null)
                .sorted(Comparator.comparing(QuantSecurityStatusHistoryBatchDTO.StatusSegment::getEffectiveStartDate))
                .collect(Collectors.toList());
        if (segments.isEmpty()) return Collections.emptyList();
        LocalDate requiredStart = security.getListingDate() != null && security.getListingDate().isAfter(start)
                ? security.getListingDate() : start;
        List<QuantSecurityStatusHistoryEntity> result = new ArrayList<>();
        for (int i = 0; i < segments.size(); i++) {
            QuantSecurityStatusHistoryBatchDTO.StatusSegment segment = segments.get(i);
            LocalDate segmentStart = segment.getEffectiveStartDate();
            LocalDate segmentEnd = segment.getEffectiveEndDate();
            if (i == 0 && !segmentStart.isBefore(requiredStart)
                    && ChronoUnit.DAYS.between(requiredStart, segmentStart) <= MAX_BOUNDARY_EXTENSION_DAYS) {
                segmentStart = requiredStart;
            }
            if (i == segments.size() - 1
                    && (Boolean.TRUE.equals(security.getListedFlag()) || officialExitBoundary)
                    && !segmentEnd.isAfter(end)
                    && ChronoUnit.DAYS.between(segmentEnd, end) <= MAX_BOUNDARY_EXTENSION_DAYS) {
                segmentEnd = end;
            }
            segmentStart = segmentStart.isBefore(requiredStart) ? requiredStart : segmentStart;
            segmentEnd = segmentEnd.isAfter(end) ? end : segmentEnd;
            if (segmentStart.isAfter(segmentEnd)) continue;
            QuantSecurityStatusHistoryEntity row = new QuantSecurityStatusHistoryEntity();
            row.setSecurityId(security.getSecurityId());
            row.setEffectiveStartDate(segmentStart);
            row.setEffectiveEndDate(segmentEnd);
            row.setListedFlag(!Boolean.FALSE.equals(segment.getListedFlag()));
            row.setStFlag(Boolean.TRUE.equals(segment.getStFlag()));
            row.setSecurityName(security.getSecurityName());
            row.setStatusSource("BAOSTOCK_IS_ST");
            row.setReliableFlag(true);
            row.setStatusNote(StringUtils.abbreviate(
                    "BaoStock历史日线isST状态；首个交易日状态仅向无交易日区间边界延伸，退市后区间不推断", 500));
            row.setCreateTime(now);
            row.setUpdateTime(now);
            result.add(row);
        }
        return result;
    }

    private String resolveProvider(String batchProvider, String itemProvider) {
        return StringUtils.defaultIfBlank(itemProvider, batchProvider);
    }

    void applyProviderEvidence(List<QuantSecurityStatusHistoryEntity> rows, String provider) {
        if (rows == null || "BaoStock".equalsIgnoreCase(provider)) return;
        if (!("SZSE".equalsIgnoreCase(provider) || "SSE".equalsIgnoreCase(provider))) {
            throw new BusinessException("交易所历史状态缺少可识别的单标的数据来源");
        }
        for (QuantSecurityStatusHistoryEntity row : rows) {
            if ("SZSE".equalsIgnoreCase(provider)) {
                row.setStatusSource("SZSE_NAME_CHANGE");
                row.setStatusNote("深交所官方简称变更历史恢复ST状态；名称链不连续时拒绝写入");
            } else {
                row.setStatusSource("SSE_RISK_ANNOUNCEMENT_DAILY_NAME");
                row.setStatusNote("上交所风险警示公告定位事件，官方历史交易日简称确认实际生效边界；证据不完整时拒绝写入");
            }
        }
    }

    void validateRange(LocalDate start, LocalDate end, LocalDate today) {
        if (start == null || end == null || start.isAfter(end)) throw new BusinessException("历史ST状态回填起止日期无效");
        if (!end.isBefore(today)) throw new BusinessException("历史ST状态回填截止日期必须早于今天");
        if (start.isBefore(LocalDate.of(1990, 1, 1))) throw new BusinessException("历史ST状态回填开始日期不能早于1990-01-01");
    }

    private synchronized void markFailed(String symbol) {
        if (StringUtils.isBlank(symbol)) return;
        String normalized = StringUtils.upperCase(symbol.trim());
        if (failedSymbols.add(normalized)) failedCount++;
    }

    private String safeMessage(RuntimeException exception) {
        return StringUtils.abbreviate(StringUtils.defaultIfBlank(
                exception.getMessage(), exception.getClass().getSimpleName()), 500);
    }

    @PreDestroy
    public void shutdown() {
        pauseRequested = true;
        executor.shutdownNow();
    }
}
