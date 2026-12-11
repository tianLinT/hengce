package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSON;
import net.lab1024.sa.admin.module.business.quant.market.config.QuantPatternStrategyConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternCurrentScreenVO;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.stereotype.Service;

import javax.annotation.PreDestroy;
import javax.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

/** 手动、单线程扫描当前上市且质量完整的股票；仅发布同一截止日的主形态研究快照。 */
@Service
public class QuantPatternCurrentScreenService {
    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantDataQualityDao dataQualityDao;
    @Resource private QuantDataQualityService dataQualityService;
    @Resource private QuantPatternStrategyVersionService patternStrategyVersionService;

    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "quant-pattern-current-screen");
        thread.setDaemon(true);
        return thread;
    });
    private final QuantPatternAnalysisEngine engine = new QuantPatternAnalysisEngine();
    private final QuantPatternCurrentScreenVO state = new QuantPatternCurrentScreenVO();
    private volatile long runSequence;
    private Future<?> runningTask;
    private List<QuantPatternCurrentScreenVO.Row> published = Collections.emptyList();
    private Map<Long, String> publishedBarChecksums = Collections.emptyMap();
    private LocalDate publishedDate;
    private LocalDateTime publishedCompletedTime;
    private LocalDateTime publishedQualityCheckTime;
    private String publishedConfigChecksum;

    public synchronized ResponseDTO<QuantPatternCurrentScreenVO> start(boolean force) {
        if ("RUNNING".equals(state.getStatus())) return ResponseDTO.ok(query(null, null, null, null, null, null, 1, 20));
        LocalDate cutoff = dataQualityService.latestCompletedTradingDate();
        if (cutoff == null) return ResponseDTO.userErrorParam("尚无已完成正式日K截止日，请先检查行情数据质量");
        LocalDateTime qualityCheckTime = dataQualityDao.selectLatestListedStockCheckTime();
        if (qualityCheckTime == null)
            return ResponseDTO.userErrorParam("尚无在市股票前复权日K质量检查时间，请先完成数据质量检查");
        QuantPatternStrategyConfig config = JSON.parseObject(
                JSON.toJSONString(patternStrategyVersionService.effectiveConfig()), QuantPatternStrategyConfig.class);
        String checksum = sha256(JSON.toJSONString(config));
        if (!force && ("COMPLETED".equals(state.getStatus()) || "COMPLETED_PARTIAL".equals(state.getStatus()))
                && publishedDate != null && publishedDate.equals(cutoff)
                && qualityCheckTime.equals(publishedQualityCheckTime)
                && checksum.equals(publishedConfigChecksum)) {
            return ResponseDTO.ok(query(null, null, null, null, null, null, 1, 20));
        }
        state.setStatus("RUNNING");
        state.setDataCutoffDate(cutoff);
        state.setConfigVersion(config.getVersion());
        state.setConfigChecksum(checksum);
        state.setStartedTime(LocalDateTime.now());
        state.setCompletedTime(null);
        state.setTotalSecurityCount(0);
        state.setListedSecurityCount(0);
        state.setProcessedSecurityCount(0);
        state.setFailedSecurityCount(0);
        state.setStaleSecurityCount(0);
        state.setInsufficientSecurityCount(0);
        state.setMatchedSecurityCount(0);
        state.setNoPatternSecurityCount(0);
        state.getRecentFailures().clear();
        state.setMessage("正在扫描本地已完成日K；每只标的只展示引擎选出的主形态");
        long runId = ++runSequence;
        runningTask = executor.submit(() -> execute(runId, cutoff, qualityCheckTime, checksum, config));
        return ResponseDTO.ok(query(null, null, null, null, null, null, 1, 20));
    }

    public synchronized ResponseDTO<QuantPatternCurrentScreenVO> cancel() {
        if (!"RUNNING".equals(state.getStatus()))
            return ResponseDTO.ok(query(null, null, null, null, null, null, 1, 20));
        ++runSequence;
        if (runningTask != null) runningTask.cancel(true);
        runningTask = null;
        state.setStatus("CANCELLED");
        state.setCompletedTime(LocalDateTime.now());
        state.setMessage("扫描已取消，未发布本轮结果；旧快照仅供查看");
        return ResponseDTO.ok(query(null, null, null, null, null, null, 1, 20));
    }

    /** 打开实时详情前重读该标的日K，拒绝用已修正的行情解释旧快照。 */
    public synchronized ResponseDTO<Boolean> verifyCurrentRow(Long securityId) {
        if (securityId == null || securityId <= 0) return ResponseDTO.userErrorParam("标的无效");
        if (!Boolean.TRUE.equals(query(null, null, null, null, null, null, 1, 1).getSnapshotCurrent()))
            return ResponseDTO.userErrorParam("筛选快照已过期，请先重新扫描");
        String expected = publishedBarChecksums.get(securityId);
        if (expected == null) return ResponseDTO.userErrorParam("该标的不在当前筛选快照中");
        try {
            List<QuantDailyQuoteEntity> bars = dailyQuoteDao.selectRecentKlinesThroughDate(
                    securityId, "forward", publishedDate, 600);
            if (bars == null || bars.size() < 120) return ResponseDTO.userErrorParam("该标的日K已不足，请重新扫描");
            Collections.reverse(bars);
            if (!publishedDate.equals(bars.get(bars.size() - 1).getTradeDate())
                    || !expected.equals(sha256(JSON.toJSONString(bars))))
                return ResponseDTO.userErrorParam("该标的日K已变化，列表证据与实时详情不一致，请重新扫描");
            return ResponseDTO.ok(true);
        } catch (RuntimeException exception) {
            return ResponseDTO.userErrorParam("暂时无法核对该标的日K，请稍后重试");
        }
    }

    public synchronized QuantPatternCurrentScreenVO query(String patternType, String direction, String phase,
                                                           String styleTag, LocalDate confirmationFrom,
                                                           LocalDate confirmationTo, Integer page, Integer pageSize) {
        QuantPatternCurrentScreenVO view = new QuantPatternCurrentScreenVO();
        view.setStatus(state.getStatus());
        view.setDataCutoffDate(state.getDataCutoffDate());
        view.setConfigVersion(state.getConfigVersion());
        view.setConfigChecksum(state.getConfigChecksum());
        view.setStartedTime(state.getStartedTime());
        view.setCompletedTime(state.getCompletedTime());
        view.setTotalSecurityCount(state.getTotalSecurityCount());
        view.setListedSecurityCount(state.getListedSecurityCount());
        view.setQualityEligiblePct(state.getListedSecurityCount() == 0 ? null
                : BigDecimal.valueOf((long) state.getTotalSecurityCount() * 100)
                .divide(BigDecimal.valueOf(state.getListedSecurityCount()), 2, RoundingMode.HALF_UP));
        view.setProcessedSecurityCount(state.getProcessedSecurityCount());
        view.setFailedSecurityCount(state.getFailedSecurityCount());
        view.setStaleSecurityCount(state.getStaleSecurityCount());
        view.setInsufficientSecurityCount(state.getInsufficientSecurityCount());
        view.setMatchedSecurityCount(state.getMatchedSecurityCount());
        view.setNoPatternSecurityCount(state.getNoPatternSecurityCount());
        int inspected = state.getProcessedSecurityCount();
        int unusable = state.getFailedSecurityCount() + state.getStaleSecurityCount()
                + state.getInsufficientSecurityCount();
        view.setUsableCoveragePct(inspected == 0 ? null : BigDecimal.valueOf((long) (inspected - unusable) * 100)
                .divide(BigDecimal.valueOf(inspected), 2, RoundingMode.HALF_UP));
        view.setMessage(state.getMessage());
        view.setRecentFailures(new ArrayList<>(state.getRecentFailures()));
        view.setSnapshotAvailable(publishedDate != null);
        view.setSnapshotDate(publishedDate);
        view.setSnapshotCompletedTime(publishedCompletedTime);
        view.setSnapshotQualityCheckTime(publishedQualityCheckTime);
        boolean liveEvidenceMatches = true;
        if (publishedDate != null && !"RUNNING".equals(state.getStatus())
                && dataQualityService != null && patternStrategyVersionService != null) {
            try {
                LocalDate liveDate = dataQualityService.latestCompletedTradingDate();
                LocalDateTime liveQualityCheckTime = dataQualityDao.selectLatestListedStockCheckTime();
                String liveConfig = sha256(JSON.toJSONString(patternStrategyVersionService.effectiveConfig()));
                liveEvidenceMatches = publishedDate.equals(liveDate)
                        && publishedQualityCheckTime != null && publishedQualityCheckTime.equals(liveQualityCheckTime)
                        && publishedConfigChecksum.equals(liveConfig);
            } catch (RuntimeException exception) {
                liveEvidenceMatches = false;
            }
        }
        view.setSnapshotCurrent(liveEvidenceMatches && publishedDate != null && publishedDate.equals(state.getDataCutoffDate())
                && publishedConfigChecksum.equals(state.getConfigChecksum())
                && ("COMPLETED".equals(state.getStatus()) || "COMPLETED_PARTIAL".equals(state.getStatus())));
        Map<String, String> options = new LinkedHashMap<>();
        options.put("TRIPLE_TOP", "三重顶");
        options.put("DOUBLE_TOP", "双顶");
        options.put("DOUBLE_BOTTOM", "双底");
        for (QuantPatternCurrentScreenVO.Row row : published) options.putIfAbsent(row.getPatternType(), row.getPatternName());
        options.forEach((code, label) -> view.getPatternOptions().add(new QuantPatternCurrentScreenVO.Option(code, label)));
        Map<String, String> styles = new LinkedHashMap<>();
        for (QuantPatternCurrentScreenVO.Row row : published) {
            String style = row.getStyleTag() == null || row.getStyleTag().trim().isEmpty()
                    ? "UNKNOWN" : row.getStyleTag();
            styles.putIfAbsent(style, styleLabel(style));
        }
        styles.forEach((code, label) -> view.getStyleOptions().add(new QuantPatternCurrentScreenVO.Option(code, label)));
        String selectedPhase = phase == null || phase.trim().isEmpty() ? "CONFIRMED" : phase.trim();
        List<QuantPatternCurrentScreenVO.Row> filtered = published.stream()
                .filter(row -> patternType == null || patternType.isEmpty() || "ALL".equals(patternType)
                        || patternType.equals(row.getPatternType()))
                .filter(row -> direction == null || direction.isEmpty() || "ALL".equals(direction)
                        || direction.equals(row.getDirection()))
                .filter(row -> phaseMatches(selectedPhase, row.getPhase()))
                .filter(row -> styleTag == null || styleTag.isEmpty() || "ALL".equals(styleTag)
                        || styleTag.equals(row.getStyleTag())
                        || "UNKNOWN".equals(styleTag) && (row.getStyleTag() == null || row.getStyleTag().trim().isEmpty()))
                .filter(row -> confirmationFrom == null || row.getConfirmationDate() != null
                        && !row.getConfirmationDate().isBefore(confirmationFrom))
                .filter(row -> confirmationTo == null || row.getConfirmationDate() != null
                        && !row.getConfirmationDate().isAfter(confirmationTo))
                .collect(Collectors.toList());
        int size = Math.max(1, Math.min(50, pageSize == null ? 20 : pageSize));
        int lastPage = filtered.isEmpty() ? 1 : 1 + (filtered.size() - 1) / size;
        int p = Math.min(lastPage, Math.max(1, page == null ? 1 : page));
        int from = (p - 1) * size;
        view.setPage(p);
        view.setPageSize(size);
        view.setTotalRows(filtered.size());
        view.setRows(new ArrayList<>(filtered.subList(from, Math.min(filtered.size(), from + size))));
        return view;
    }

    private void execute(long runId, LocalDate cutoff, LocalDateTime qualityCheckTime,
                         String checksum, QuantPatternStrategyConfig config) {
        try {
            List<QuantSecurityEntity> securities = securityDao.selectBacktestUniverse("STOCK");
            if (Thread.currentThread().isInterrupted() || runId != runSequence) return;
            if (securities == null) throw new IllegalStateException("无法读取日K质量合格的股票全集");
            int listed = securityDao.countListedSecurities("STOCK");
            synchronized (this) {
                if (runId != runSequence || !"RUNNING".equals(state.getStatus())) return;
                state.setTotalSecurityCount(securities.size());
                state.setListedSecurityCount(listed);
            }
            List<QuantPatternCurrentScreenVO.Row> found = new ArrayList<>();
            Map<Long, String> barChecksums = new LinkedHashMap<>();
            for (QuantSecurityEntity security : securities) {
                if (Thread.currentThread().isInterrupted() || runId != runSequence) return;
                try {
                    if (security == null || security.getSecurityId() == null) throw new IllegalStateException("标的主数据不完整");
                    List<QuantDailyQuoteEntity> bars = dailyQuoteDao.selectRecentKlinesThroughDate(
                            security.getSecurityId(), "forward", cutoff, 600);
                    if (Thread.currentThread().isInterrupted() || runId != runSequence) return;
                    if (bars == null || bars.size() < 120) {
                        synchronized (this) {
                            if (runId != runSequence) return;
                            state.setInsufficientSecurityCount(state.getInsufficientSecurityCount() + 1);
                        }
                        continue;
                    }
                    Collections.reverse(bars);
                    if (!cutoff.equals(bars.get(bars.size() - 1).getTradeDate())) {
                        synchronized (this) {
                            if (runId != runSequence) return;
                            state.setStaleSecurityCount(state.getStaleSecurityCount() + 1);
                        }
                        continue;
                    }
                    validateScreenBars(bars);
                    QuantPatternAnalysisVO analysis = engine.analyze(bars, "day", config);
                    if (Thread.currentThread().isInterrupted() || runId != runSequence) return;
                    if (analysis != null && "REGIME_ONLY".equals(analysis.getStatus())) {
                        synchronized (this) {
                            if (runId != runSequence) return;
                            state.setNoPatternSecurityCount(state.getNoPatternSecurityCount() + 1);
                        }
                        continue;
                    }
                    if (analysis == null || !"DETECTED".equals(analysis.getStatus())
                            || analysis.getPatternType() == null)
                        throw new IllegalStateException("形态引擎未返回可归类的研判状态");
                    found.add(toRow(security, analysis));
                    barChecksums.put(security.getSecurityId(), sha256(JSON.toJSONString(bars)));
                    synchronized (this) {
                        if (runId != runSequence) return;
                        state.setMatchedSecurityCount(found.size());
                    }
                } catch (RuntimeException exception) {
                    synchronized (this) {
                        if (runId != runSequence) return;
                        state.setFailedSecurityCount(state.getFailedSecurityCount() + 1);
                        if (state.getRecentFailures().size() < 5) state.getRecentFailures().add(
                                "标的" + (security == null ? "未知" : security.getSymbol()) + "扫描失败："
                                        + (exception instanceof IllegalArgumentException
                                        ? exception.getMessage() : exception.getClass().getSimpleName()));
                    }
                } finally {
                    synchronized (this) {
                        if (runId == runSequence) state.setProcessedSecurityCount(state.getProcessedSecurityCount() + 1);
                    }
                }
            }
            found.sort(Comparator.comparing(QuantPatternCurrentScreenVO.Row::getConfirmationDate,
                    Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(QuantPatternCurrentScreenVO.Row::getConfidence,
                            Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(QuantPatternCurrentScreenVO.Row::getSymbol,
                            Comparator.nullsLast(Comparator.naturalOrder())));
            boolean inputStillCurrent;
            try {
                inputStillCurrent = cutoff.equals(dataQualityService.latestCompletedTradingDate())
                        && qualityCheckTime.equals(dataQualityDao.selectLatestListedStockCheckTime())
                        && checksum.equals(sha256(JSON.toJSONString(patternStrategyVersionService.effectiveConfig())));
            } catch (RuntimeException exception) {
                inputStillCurrent = false;
            }
            synchronized (this) {
                if (runId != runSequence || !"RUNNING".equals(state.getStatus())) return;
                if (!inputStillCurrent) {
                    state.setStatus("FAILED");
                    runningTask = null;
                    state.setCompletedTime(LocalDateTime.now());
                    state.setMessage("扫描期间日K截止日、质量检查或形态参数发生变化，未发布本轮快照；请确认数据稳定后重新扫描");
                    return;
                }
                int gaps = state.getFailedSecurityCount() + state.getStaleSecurityCount() + state.getInsufficientSecurityCount();
                int usable = state.getProcessedSecurityCount() - gaps;
                if (usable == 0) {
                    state.setStatus("FAILED");
                    runningTask = null;
                    state.setCompletedTime(LocalDateTime.now());
                    state.setMessage("本轮没有可用的同日、足量日K：已检查" + state.getProcessedSecurityCount()
                            + "只，失败" + state.getFailedSecurityCount() + "只、过期" + state.getStaleSecurityCount()
                            + "只、不足" + state.getInsufficientSecurityCount() + "只；未发布空快照，旧快照仅供查看");
                    return;
                }
                published = Collections.unmodifiableList(new ArrayList<>(found));
                publishedBarChecksums = Collections.unmodifiableMap(new LinkedHashMap<>(barChecksums));
                publishedDate = cutoff;
                publishedConfigChecksum = checksum;
                publishedQualityCheckTime = qualityCheckTime;
                publishedCompletedTime = LocalDateTime.now();
                state.setCompletedTime(publishedCompletedTime);
                state.setStatus(gaps == 0 ? "COMPLETED" : "COMPLETED_PARTIAL");
                runningTask = null;
                state.setMessage("扫描完成：" + found.size() + "只识别到主形态，"
                        + state.getNoPatternSecurityCount() + "只仅有趋势/区间观察；"
                        + gaps + "只因失败、日K过期或不足未纳入");
            }
        } catch (RuntimeException exception) {
            synchronized (this) {
                if (runId != runSequence || !"RUNNING".equals(state.getStatus())) return;
                state.setStatus("FAILED");
                runningTask = null;
                state.setCompletedTime(LocalDateTime.now());
                state.setMessage("当前扫描失败：" + exception.getClass().getSimpleName() + "；旧快照仅供查看");
            }
        }
    }

    private boolean phaseMatches(String requested, String actual) {
        if ("ALL".equals(requested)) return true;
        if ("FORMING_OR_PENDING".equals(requested)) return "FORMING".equals(actual)
                || "BREAKOUT_PENDING".equals(actual);
        if ("TARGET_COMPLETED".equals(requested)) return "TARGET_REACHED".equals(actual)
                || "TARGET_OVERSHOT".equals(actual) || "EXHAUSTED".equals(actual);
        if ("INVALID_OR_EXPIRED".equals(requested)) return "INVALIDATED".equals(actual)
                || "FALSE_BREAKOUT".equals(actual) || "STALE".equals(actual);
        return requested.equals(actual);
    }

    private void validateScreenBars(List<QuantDailyQuoteEntity> bars) {
        LocalDate previousDate = null;
        for (QuantDailyQuoteEntity bar : bars) {
            if (bar == null || bar.getTradeDate() == null || previousDate != null
                    && !bar.getTradeDate().isAfter(previousDate))
                throw new IllegalArgumentException("日K日期缺失或重复");
            previousDate = bar.getTradeDate();
            BigDecimal open = bar.getOpenPrice();
            BigDecimal high = bar.getHighPrice();
            BigDecimal low = bar.getLowPrice();
            BigDecimal close = bar.getClosePrice();
            if (open == null || high == null || low == null || close == null
                    || open.signum() <= 0 || high.signum() <= 0 || low.signum() <= 0 || close.signum() <= 0
                    || high.compareTo(open.max(close)) < 0 || low.compareTo(open.min(close)) > 0
                    || high.compareTo(low) < 0 || bar.getVolume() != null && bar.getVolume() < 0
                    || bar.getAmount() != null && bar.getAmount().signum() < 0
                    || bar.getVolume() != null && bar.getVolume() == 0
                    && bar.getAmount() != null && bar.getAmount().signum() > 0)
                throw new IllegalArgumentException("日K价格或成交字段异常");
        }
    }

    private String styleLabel(String style) {
        switch (style) {
            case "MAIN_BOARD": return "主板";
            case "CHINEXT": return "创业板";
            case "STAR": return "科创板";
            case "BSE": return "北交所";
            case "UNKNOWN": return "板块未标注";
            default: return style;
        }
    }

    private QuantPatternCurrentScreenVO.Row toRow(QuantSecurityEntity security, QuantPatternAnalysisVO result) {
        QuantPatternCurrentScreenVO.Row row = new QuantPatternCurrentScreenVO.Row();
        row.setSecurityId(security.getSecurityId());
        row.setSecurityType(security.getSecurityType());
        row.setSecurityName(security.getSecurityName());
        row.setSymbol(security.getSymbol());
        row.setMarket(security.getMarket());
        row.setStyleTag(security.getStyleTag());
        row.setIndustryName(security.getIndustryName());
        row.setPatternType(result.getPatternType());
        row.setPatternName(result.getPatternName());
        row.setDirection(result.getDirection());
        row.setPhase(result.getSignalState() == null ? result.getPhase() : result.getSignalState());
        row.setConfirmationDate(result.getConfirmationDate());
        row.setLatestTradeDate(result.getLatestTradeDate());
        row.setLatestPrice(result.getLatestPrice());
        row.setConfirmationPrice(result.getConfirmationPrice());
        row.setSoftInvalidationPrice(result.getSoftInvalidationPrice());
        row.setHardInvalidationPrice(result.getHardInvalidationPrice());
        for (QuantPatternAnalysisVO.Anchor anchor : result.getAnchors()) {
            if (anchor == null || anchor.getPrice() == null) continue;
            if ("SUPPORT".equals(anchor.getRole())) row.setSupportPrice(anchor.getPrice());
            if ("RESISTANCE".equals(anchor.getRole())) row.setResistancePrice(anchor.getPrice());
        }
        if ("INVALIDATED".equals(row.getPhase()) || "FALSE_BREAKOUT".equals(row.getPhase())
                || "STALE".equals(row.getPhase()) || "EXHAUSTED".equals(row.getPhase())) {
            row.setInvalidationReason(result.getSummary());
        }
        row.setConfidence(result.getConfidence());
        row.setConfigVersion(result.getConfigVersion());
        row.setDataQualityStatus("COMPLETE");
        row.setSummary(result.getSummary());
        return row;
    }

    private String sha256(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte item : bytes) hex.append(String.format("%02x", item & 0xff));
            return hex.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("无法计算形态扫描参数指纹", exception);
        }
    }

    @PreDestroy
    public void stop() { executor.shutdownNow(); }
}
