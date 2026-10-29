package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateManualReviewDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateManualReviewEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateForwardValidationVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantMarketService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.WeekFields;
import java.util.*;

@Slf4j
@Service
public class QuantCandidateForwardValidationService {

    private static final int RECENT_DRIFT_DAYS = 20;
    private static final int BASELINE_DRIFT_DAYS = 60;
    private static final int MIN_DRIFT_WINDOW_DAYS = 10;
    private static final int MIN_FACTOR_OUTCOME_SAMPLES = 10;
    private static final int MIN_HORIZON_SAMPLES = 50;
    private static final int TWO_WEEK_TRIAL_LIMIT = 5;
    private static final List<String> FACTOR_CODES = Arrays.asList(
            "TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL");

    @Resource
    private QuantCandidateRankSnapshotDao snapshotDao;
    @Resource
    private QuantCandidateManualReviewDao manualReviewDao;
    @Resource
    private QuantMarketService quantMarketService;

    public CandidateForwardValidationVO summary(String securityType, Integer lookbackDays) {
        return summary(null, securityType, lookbackDays);
    }

    public CandidateForwardValidationVO summary(Long employeeId, String securityType, Integer lookbackDays) {
        String type = normalizeType(securityType);
        int days = lookbackDays == null ? 180 : Math.max(30, Math.min(730, lookbackDays));
        CandidateForwardValidationVO result = new CandidateForwardValidationVO();
        result.setSecurityType(type);
        result.setLookbackDays(days);
        result.setStartDate(LocalDate.now().minusDays(days));
        result.setEndDate(LocalDate.now());
        result.setGeneratedTime(LocalDateTime.now());
        List<QuantCandidateRankSnapshotEntity> rows;
        try {
            rows = snapshotDao.selectForwardValidationRows(type, result.getStartDate());
        } catch (Exception exception) {
            log.warn("load candidate forward validation failed, check forward outcome upgrade SQL", exception);
            result.setStorageAvailable(false);
            result.setConclusion("数据库尚未升级");
            result.setNote("请先执行20260830候选前向结果增量SQL，再等待每日正式快照积累。");
            return result;
        }
        if (rows == null) rows = Collections.emptyList();
        LocalDate today = result.getEndDate();
        rows = rows.stream()
                .filter(row -> row != null && row.getQuoteDate() != null
                        && !row.getQuoteDate().isAfter(today))
                .collect(java.util.stream.Collectors.toList());
        if (rows.isEmpty()) {
            result.setConclusion("等待正式样本");
            result.setNote("当前区间没有系统正式候选快照。请确认18:00快照任务已启用，且收盘日K覆盖率不低于90%。");
            return result;
        }

        int queriedCount = rows.size();
        Long latestStrategyVersionId = latestStrategyVersionId(rows);
        rows = rows.stream().filter(row -> Objects.equals(latestStrategyVersionId, row.getStrategyVersionId()))
                .collect(java.util.stream.Collectors.toList());
        if (rows.isEmpty()) {
            result.setConclusion("等待正式样本");
            result.setNote("最新策略版本尚无可用正式候选快照。");
            return result;
        }
        result.setStrategyVersionId(latestStrategyVersionId);
        int versionSelectedCount = rows.size();
        String factorConfigFingerprint = latestFactorConfigFingerprint(rows);
        rows = rows.stream()
                .filter(row -> Objects.equals(factorConfigFingerprint, factorConfigFingerprint(row)))
                .collect(java.util.stream.Collectors.toList());
        result.setFactorConfigFingerprint(factorConfigFingerprint);
        result.setExcludedOtherConfigCount(versionSelectedCount - rows.size());
        result.setSelectedCount(rows.size());
        result.setExcludedOtherVersionCount(queriedCount - versionSelectedCount);

        Map<LocalDate, List<QuantCandidateRankSnapshotEntity>> byDate = new TreeMap<>();
        for (QuantCandidateRankSnapshotEntity row : rows) {
            if (row.getQuoteDate() != null) byDate.computeIfAbsent(row.getQuoteDate(), key -> new ArrayList<>()).add(row);
        }
        result.setSnapshotDays(byDate.size());
        result.setStartDate(byDate.keySet().iterator().next());
        result.setEndDate(new ArrayList<>(byDate.keySet()).get(byDate.size() - 1));
        for (int horizon : new int[]{5, 10, 20}) result.getHorizons().add(summarize(rows, horizon));
        fillDailyAndConcentration(result, byDate);
        result.setInvalidationReasons(namedCounts(reasonCounts(rows), rows.size(), 8));
        result.setTopIndustries(namedCounts(industryCounts(rows), rows.size(), 8));
        fillTwoWeekTrial(result, byDate);
        fillChallenger(result, rows);
        result.setDrift(buildDrift(rows, byDate));
        ManualReviewContext reviewContext = loadManualReviewContext(employeeId, result);
        fillManualReviewOutcome(result, rows, reviewContext);
        result.setAttribution(buildAttribution(rows, reviewContext));
        fillConclusion(result);
        applyDriftConclusion(result);
        return result;
    }

    private String latestFactorConfigFingerprint(List<QuantCandidateRankSnapshotEntity> rows) {
        LocalDate latestDate = rows.stream().map(QuantCandidateRankSnapshotEntity::getQuoteDate)
                .filter(Objects::nonNull).max(LocalDate::compareTo).orElse(null);
        Map<String, Integer> counts = new LinkedHashMap<>();
        rows.stream().filter(row -> Objects.equals(latestDate, row.getQuoteDate()))
                .sorted(Comparator.comparing(QuantCandidateRankSnapshotEntity::getRankNo,
                        Comparator.nullsLast(Integer::compareTo)))
                .map(this::factorConfigFingerprint).filter(StringUtils::isNotBlank)
                .forEach(value -> counts.put(value, counts.getOrDefault(value, 0) + 1));
        String selected = null;
        int maximum = 0;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > maximum) {
                selected = entry.getKey();
                maximum = entry.getValue();
            }
        }
        return selected;
    }

    private String factorConfigFingerprint(QuantCandidateRankSnapshotEntity row) {
        if (row == null || StringUtils.isBlank(row.getFactorScoreJson())) return null;
        try {
            JSONObject scores = JSON.parseObject(row.getFactorScoreJson());
            JSONObject context = scores == null ? null : scores.getJSONObject("_c");
            return context == null ? null : StringUtils.trimToNull(context.getString("fp"));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String normalizeType(String value) {
        String type = value == null ? "STOCK" : value.trim().toUpperCase(Locale.ROOT);
        return Arrays.asList("STOCK", "ETF", "ALL").contains(type) ? type : "STOCK";
    }

    private ManualReviewContext loadManualReviewContext(Long employeeId, CandidateForwardValidationVO result) {
        ManualReviewContext context = new ManualReviewContext();
        if (employeeId == null || manualReviewDao == null) {
            context.storageAvailable = false;
            context.note = employeeId == null ? "登录用户为空，暂不统计人工复核后的前向表现。"
                    : "人工复核台账服务未初始化，暂不统计人工复核后的前向表现。";
            return context;
        }
        try {
            List<QuantCandidateManualReviewEntity> reviews = manualReviewDao.selectByDateRange(
                    employeeId, result.getSecurityType(), result.getStartDate());
            if (reviews != null) {
                for (QuantCandidateManualReviewEntity review : reviews) {
                    if (review.getQuoteDate() == null || review.getSecurityId() == null) continue;
                    context.reviews.put(reviewKey(review.getQuoteDate(), review.getSecurityId()), review);
                }
            }
        } catch (Exception exception) {
            log.warn("load manual review outcome failed, check V40 SQL", exception);
            context.storageAvailable = false;
            context.note = "候选复核台账不可用，请先执行V40数据库升级脚本；正式候选前向验证不受影响。";
        }
        return context;
    }

    private void fillManualReviewOutcome(CandidateForwardValidationVO result,
                                         List<QuantCandidateRankSnapshotEntity> rows,
                                         ManualReviewContext reviewContext) {
        CandidateForwardValidationVO.ManualReviewOutcomeVO outcome = result.getManualReviewOutcome();
        if (!reviewContext.storageAvailable) {
            outcome.setStorageAvailable(false);
            outcome.setNote(reviewContext.note);
            return;
        }
        if (reviewContext.reviews.isEmpty()) {
            outcome.setNote("当前区间尚无人工复核记录；先在今日复核队列标记候选，再等待T+5/T+10/T+20成熟。");
            return;
        }
        Map<String, ManualReviewAccumulator> groups = new LinkedHashMap<>();
        for (String status : Arrays.asList("REVIEWED", "WATCH", "SKIP")) {
            groups.put(status, new ManualReviewAccumulator(status));
        }
        int matched = 0;
        List<MatchedManualReview> matchedRows = new ArrayList<>();
        for (QuantCandidateRankSnapshotEntity row : rows) {
            if (row.getQuoteDate() == null || row.getSecurityId() == null) continue;
            QuantCandidateManualReviewEntity review = reviewContext.reviews.get(reviewKey(row.getQuoteDate(), row.getSecurityId()));
            if (review == null) continue;
            String status = normalizeReviewStatus(review.getReviewStatus());
            ManualReviewAccumulator group = groups.computeIfAbsent(status, ManualReviewAccumulator::new);
            group.add(row);
            matchedRows.add(new MatchedManualReview(status, row));
            matched++;
        }
        outcome.setReviewedCount(matched);
        for (ManualReviewAccumulator group : groups.values()) {
            if (group.reviewedCount == 0) continue;
            outcome.getStatuses().add(group.toVO());
        }
        evaluateManualReviewOutcome(outcome);
        fillManualReviewExceptions(outcome, matchedRows);
        outcome.setNote(matched == 0
                ? "已有人工复核记录，但尚未匹配到当前正式策略版本的前向候选；继续等待正式快照和前向结果成熟。"
                : manualReviewOutcomeNote(outcome));
    }

    CandidateForwardValidationVO.RecommendationAttributionVO buildAttribution(
            List<QuantCandidateRankSnapshotEntity> rows, ManualReviewContext reviewContext) {
        CandidateForwardValidationVO.RecommendationAttributionVO result =
                new CandidateForwardValidationVO.RecommendationAttributionVO();
        result.setManualReviewAvailable(reviewContext.storageAvailable);
        if (rows == null || rows.isEmpty()) {
            result.setNote("暂无正式候选快照，无法生成周月归因。");
            return result;
        }
        Map<String, List<QuantCandidateRankSnapshotEntity>> weekly = new TreeMap<>();
        Map<String, List<QuantCandidateRankSnapshotEntity>> monthly = new TreeMap<>();
        WeekFields weekFields = WeekFields.ISO;
        for (QuantCandidateRankSnapshotEntity row : rows) {
            if (row == null || row.getQuoteDate() == null) continue;
            LocalDate date = row.getQuoteDate();
            int weekYear = date.get(weekFields.weekBasedYear());
            int week = date.get(weekFields.weekOfWeekBasedYear());
            weekly.computeIfAbsent(String.format(Locale.ROOT, "%04d-W%02d", weekYear, week), key -> new ArrayList<>()).add(row);
            monthly.computeIfAbsent(YearMonth.from(date).toString(), key -> new ArrayList<>()).add(row);
        }
        result.setWeekly(buildAttributionPeriods("WEEK", weekly, reviewContext, 12));
        result.setMonthly(buildAttributionPeriods("MONTH", monthly, reviewContext, 12));
        result.setNote(reviewContext.storageAvailable
                ? "按最新正式策略版本自动归因；每个周期统一使用可用的最长成熟检查点，周月结果不会反向修改推荐。"
                : "周月有效/弱势推荐已生成；人工复核台账不可用，因此漏选统计暂不可用。");
        return result;
    }

    private List<CandidateForwardValidationVO.AttributionPeriodVO> buildAttributionPeriods(
            String periodType,
            Map<String, List<QuantCandidateRankSnapshotEntity>> grouped,
            ManualReviewContext reviewContext,
            int limit) {
        List<Map.Entry<String, List<QuantCandidateRankSnapshotEntity>>> entries = new ArrayList<>(grouped.entrySet());
        Collections.reverse(entries);
        List<CandidateForwardValidationVO.AttributionPeriodVO> result = new ArrayList<>();
        for (Map.Entry<String, List<QuantCandidateRankSnapshotEntity>> entry : entries) {
            if (result.size() >= limit) break;
            result.add(buildAttributionPeriod(periodType, entry.getKey(), entry.getValue(), reviewContext));
        }
        return result;
    }

    private CandidateForwardValidationVO.AttributionPeriodVO buildAttributionPeriod(
            String periodType,
            String periodKey,
            List<QuantCandidateRankSnapshotEntity> rows,
            ManualReviewContext reviewContext) {
        CandidateForwardValidationVO.AttributionPeriodVO result =
                new CandidateForwardValidationVO.AttributionPeriodVO();
        result.setPeriodType(periodType);
        result.setPeriodKey(periodKey);
        result.setPeriodLabel("WEEK".equals(periodType) ? periodKey.replace("-W", "年第") + "周" : periodKey + "月");
        result.setSelectedCount(rows.size());
        result.setStartDate(rows.stream().map(QuantCandidateRankSnapshotEntity::getQuoteDate).min(LocalDate::compareTo).orElse(null));
        result.setEndDate(rows.stream().map(QuantCandidateRankSnapshotEntity::getQuoteDate).max(LocalDate::compareTo).orElse(null));
        int horizon = attributionHorizon(rows);
        result.setEvaluationHorizonDays(horizon == 0 ? null : horizon);
        if (horizon == 0) {
            result.setMaturedCount(0);
            result.setMaturityPct(BigDecimal.ZERO);
            result.setConclusion("等待成熟");
            return result;
        }
        List<BigDecimal> excessValues = new ArrayList<>();
        Map<String, Integer> effectiveIndustries = new HashMap<>();
        Map<String, Integer> weakIndustries = new HashMap<>();
        Map<String, Integer> weakReasons = new HashMap<>();
        int hits = 0;
        int effective = 0;
        int weak = 0;
        int missed = 0;
        for (QuantCandidateRankSnapshotEntity row : rows) {
            BigDecimal excess = value(row, horizon, 2);
            if (excess == null) continue;
            excessValues.add(excess);
            if (excess.signum() > 0) hits++;
            if (excess.compareTo(new BigDecimal("0.5000")) > 0) {
                effective++;
                increment(effectiveIndustries, normalizedIndustry(row.getIndustryName()));
                QuantCandidateManualReviewEntity review = reviewContext.reviews.get(reviewKey(row.getQuoteDate(), row.getSecurityId()));
                String status = review == null ? "" : normalizeReviewStatus(review.getReviewStatus());
                if ("SKIP".equals(status) || "WATCH".equals(status)) missed++;
            } else if (excess.compareTo(new BigDecimal("-0.5000")) <= 0) {
                weak++;
                increment(weakIndustries, normalizedIndustry(row.getIndustryName()));
                increment(weakReasons, StringUtils.defaultIfBlank(row.getInvalidationNote(), "到期超额收益偏弱"));
            }
        }
        int matured = excessValues.size();
        result.setMaturedCount(matured);
        result.setMaturityPct(ratePct(matured, rows.size()));
        result.setEffectiveCount(effective);
        result.setWeakSelectedCount(weak);
        result.setMissedStrongCount(missed);
        result.setHitRatePct(ratePct(hits, matured));
        result.setAverageExcessPct(average(excessValues));
        result.setEffectiveIndustries(namedCounts(effectiveIndustries, Math.max(1, effective), 3));
        result.setWeakIndustries(namedCounts(weakIndustries, Math.max(1, weak), 3));
        result.setWeakReasons(namedCounts(weakReasons, Math.max(1, weak), 3));
        if (matured < 5) result.setConclusion("样本不足");
        else if (result.getAverageExcessPct() != null && result.getAverageExcessPct().signum() > 0 && effective > weak) result.setConclusion("有效推荐占优");
        else if (weak > effective) result.setConclusion("弱势推荐偏多");
        else result.setConclusion("表现分化");
        return result;
    }

    private int attributionHorizon(List<QuantCandidateRankSnapshotEntity> rows) {
        for (int horizon : new int[]{20, 10, 5}) {
            int count = 0;
            for (QuantCandidateRankSnapshotEntity row : rows) if (value(row, horizon, 2) != null) count++;
            if (count >= 5) return horizon;
        }
        for (int horizon : new int[]{20, 10, 5}) {
            for (QuantCandidateRankSnapshotEntity row : rows) if (value(row, horizon, 2) != null) return horizon;
        }
        return 0;
    }

    private void increment(Map<String, Integer> values, String key) {
        values.put(key, values.getOrDefault(key, 0) + 1);
    }

    private void fillManualReviewExceptions(CandidateForwardValidationVO.ManualReviewOutcomeVO outcome,
                                            List<MatchedManualReview> matchedRows) {
        Integer horizon = outcome.getEvaluationHorizonDays();
        if (horizon == null || matchedRows == null || matchedRows.isEmpty()) return;
        List<MatchedManualReview> exceptions = new ArrayList<>();
        Set<Long> securityIds = new LinkedHashSet<>();
        for (MatchedManualReview item : matchedRows) {
            BigDecimal excess = value(item.row, horizon, 2);
            if (excess == null) continue;
            boolean reviewedWeak = "REVIEWED".equals(item.status) && excess.signum() < 0;
            boolean skippedStrong = "SKIP".equals(item.status) && excess.signum() > 0;
            if (!reviewedWeak && !skippedStrong) continue;
            exceptions.add(item);
            if (item.row.getSecurityId() != null) securityIds.add(item.row.getSecurityId());
        }
        exceptions.sort((left, right) -> {
            BigDecimal leftAbs = value(left.row, horizon, 2).abs();
            BigDecimal rightAbs = value(right.row, horizon, 2).abs();
            return rightAbs.compareTo(leftAbs);
        });
        Map<Long, QuantSecurityEntity> securities = loadSecurities(securityIds);
        for (MatchedManualReview item : exceptions.subList(0, Math.min(8, exceptions.size()))) {
            QuantCandidateRankSnapshotEntity row = item.row;
            QuantSecurityEntity security = securities.get(row.getSecurityId());
            BigDecimal excess = value(row, horizon, 2);
            CandidateForwardValidationVO.ManualReviewExceptionVO vo =
                    new CandidateForwardValidationVO.ManualReviewExceptionVO();
            vo.setQuoteDate(row.getQuoteDate());
            vo.setSecurityId(row.getSecurityId());
            vo.setSecurityType(row.getSecurityType());
            vo.setSymbol(security == null ? null : security.getSymbol());
            vo.setSecurityName(security == null ? "标的#" + row.getSecurityId() : security.getSecurityName());
            vo.setIndustryName(normalizedIndustry(row.getIndustryName()));
            vo.setRankNo(row.getRankNo());
            vo.setRecommendationScore(row.getStableRecommendationScore() == null
                    ? row.getRawRecommendationScore() : row.getStableRecommendationScore());
            vo.setReviewStatus(item.status);
            vo.setReviewStatusLabel(reviewStatusLabel(item.status));
            vo.setHorizonDays(horizon);
            vo.setExcessPct(excess);
            vo.setExceptionType("REVIEWED".equals(item.status) ? "WEAK_REVIEWED" : "MISSED_STRONG");
            vo.setNote("REVIEWED".equals(item.status)
                    ? "已复核但T+" + horizon + "超额为负，复盘是否追高、忽略风险或证据不足"
                    : "暂不考虑但T+" + horizon + "超额为正，复盘是否漏掉有效信号");
            outcome.getExceptions().add(vo);
        }
    }

    private void evaluateManualReviewOutcome(CandidateForwardValidationVO.ManualReviewOutcomeVO outcome) {
        CandidateForwardValidationVO.ManualReviewStatusOutcomeVO reviewed = manualReviewStatus(outcome, "REVIEWED");
        if (reviewed == null) {
            outcome.setOutcomeStatus("INSUFFICIENT");
            outcome.setOutcomeStatusLabel("样本不足");
            return;
        }
        int horizon = chooseManualReviewHorizon(reviewed, manualReviewStatus(outcome, "SKIP"));
        outcome.setEvaluationHorizonDays(horizon == 0 ? null : horizon);
        if (horizon == 0 || sampleCount(reviewed, horizon) < 5) {
            outcome.setOutcomeStatus("INSUFFICIENT");
            outcome.setOutcomeStatusLabel("样本不足");
            return;
        }
        BigDecimal reviewedExcess = averageExcess(reviewed, horizon);
        CandidateForwardValidationVO.ManualReviewStatusOutcomeVO skipped = manualReviewStatus(outcome, "SKIP");
        BigDecimal skippedExcess = skipped == null || sampleCount(skipped, horizon) < 5
                ? null : averageExcess(skipped, horizon);
        BigDecimal diff = skippedExcess == null ? null : subtract(reviewedExcess, skippedExcess);
        outcome.setReviewedVsSkippedExcessDiffPct(diff);
        if (reviewedExcess == null) {
            outcome.setOutcomeStatus("INSUFFICIENT");
            outcome.setOutcomeStatusLabel("样本不足");
        } else if (reviewedExcess.compareTo(BigDecimal.ZERO) > 0
                && (diff == null || diff.compareTo(BigDecimal.ZERO) > 0)) {
            outcome.setOutcomeStatus("POSITIVE");
            outcome.setOutcomeStatusLabel("复核有效");
        } else if (reviewedExcess.compareTo(BigDecimal.ZERO) < 0
                && diff != null && diff.compareTo(new BigDecimal("-0.5000")) <= 0) {
            outcome.setOutcomeStatus("NEGATIVE");
            outcome.setOutcomeStatusLabel("复核反向风险");
        } else {
            outcome.setOutcomeStatus("WATCH");
            outcome.setOutcomeStatusLabel("继续观察");
        }
    }

    private int chooseManualReviewHorizon(CandidateForwardValidationVO.ManualReviewStatusOutcomeVO reviewed,
                                          CandidateForwardValidationVO.ManualReviewStatusOutcomeVO skipped) {
        for (int horizon : new int[]{20, 10, 5}) {
            if (sampleCount(reviewed, horizon) >= 5
                    && (skipped == null || sampleCount(skipped, horizon) == 0 || sampleCount(skipped, horizon) >= 5)) {
                return horizon;
            }
        }
        return 0;
    }

    private CandidateForwardValidationVO.ManualReviewStatusOutcomeVO manualReviewStatus(
            CandidateForwardValidationVO.ManualReviewOutcomeVO outcome, String status) {
        for (CandidateForwardValidationVO.ManualReviewStatusOutcomeVO item : outcome.getStatuses()) {
            if (status.equals(item.getReviewStatus())) return item;
        }
        return null;
    }

    private int sampleCount(CandidateForwardValidationVO.ManualReviewStatusOutcomeVO item, int horizon) {
        if (item == null) return 0;
        if (horizon == 5) return item.getForward5SampleCount() == null ? 0 : item.getForward5SampleCount();
        if (horizon == 10) return item.getForward10SampleCount() == null ? 0 : item.getForward10SampleCount();
        return item.getForward20SampleCount() == null ? 0 : item.getForward20SampleCount();
    }

    private BigDecimal averageExcess(CandidateForwardValidationVO.ManualReviewStatusOutcomeVO item, int horizon) {
        if (item == null) return null;
        if (horizon == 5) return item.getForward5AverageExcessPct();
        if (horizon == 10) return item.getForward10AverageExcessPct();
        return item.getForward20AverageExcessPct();
    }

    private String manualReviewOutcomeNote(CandidateForwardValidationVO.ManualReviewOutcomeVO outcome) {
        String base = "按人工复核状态对成熟前向结果分组统计，仅用于评估人工筛选质量，不自动改变策略。";
        if ("POSITIVE".equals(outcome.getOutcomeStatus())) {
            return base + " 已复核组在T+" + outcome.getEvaluationHorizonDays() + "表现为正"
                    + (outcome.getReviewedVsSkippedExcessDiffPct() == null ? "。" : "，且相对暂不考虑组更优。");
        }
        if ("NEGATIVE".equals(outcome.getOutcomeStatus())) {
            return base + " 已复核组在T+" + outcome.getEvaluationHorizonDays()
                    + "弱于暂不考虑组，需复盘人工筛选是否过度追高或忽略风险。";
        }
        if ("WATCH".equals(outcome.getOutcomeStatus())) {
            return base + " 当前人工复核效果尚不稳定，继续积累成熟样本。";
        }
        return base + " 当前成熟样本不足，暂不评价人工复核效果。";
    }

    private String reviewKey(LocalDate quoteDate, Long securityId) {
        return quoteDate + "#" + securityId;
    }

    private String normalizeReviewStatus(String status) {
        String value = status == null ? "" : status.trim().toUpperCase(Locale.ROOT);
        return Arrays.asList("REVIEWED", "WATCH", "SKIP").contains(value) ? value : "REVIEWED";
    }

    private String reviewStatusLabel(String status) {
        if ("WATCH".equals(status)) return "继续观察";
        if ("SKIP".equals(status)) return "暂不考虑";
        return "已复核";
    }

    private Long latestStrategyVersionId(List<QuantCandidateRankSnapshotEntity> rows) {
        LocalDate latestDate = rows.stream().map(QuantCandidateRankSnapshotEntity::getQuoteDate)
                .filter(Objects::nonNull).max(LocalDate::compareTo).orElse(null);
        if (latestDate == null) return null;
        Map<Long, Integer> counts = new LinkedHashMap<>();
        for (QuantCandidateRankSnapshotEntity row : rows) {
            if (!latestDate.equals(row.getQuoteDate())) continue;
            if (row.getStrategyVersionId() != null) {
                counts.put(row.getStrategyVersionId(), counts.getOrDefault(row.getStrategyVersionId(), 0) + 1);
            }
        }
        if (counts.isEmpty()) return null;
        return counts.entrySet().stream().max(Comparator
                .comparingInt((Map.Entry<Long, Integer> entry) -> entry.getValue())
                .thenComparingLong(Map.Entry::getKey)).map(Map.Entry::getKey).orElse(null);
    }

    CandidateForwardValidationVO.DriftSummaryVO buildDrift(
            List<QuantCandidateRankSnapshotEntity> rows,
            Map<LocalDate, List<QuantCandidateRankSnapshotEntity>> byDate) {
        CandidateForwardValidationVO.DriftSummaryVO result = new CandidateForwardValidationVO.DriftSummaryVO();
        List<LocalDate> dates = new ArrayList<>(byDate.keySet());
        Collections.sort(dates);
        int recentFrom = Math.max(0, dates.size() - RECENT_DRIFT_DAYS);
        int baselineFrom = Math.max(0, recentFrom - BASELINE_DRIFT_DAYS);
        List<LocalDate> baselineDates = dates.subList(baselineFrom, recentFrom);
        List<LocalDate> recentDates = dates.subList(recentFrom, dates.size());
        result.setBaselineWindowDays(baselineDates.size());
        result.setRecentWindowDays(recentDates.size());
        if (!baselineDates.isEmpty()) {
            result.setBaselineStartDate(baselineDates.get(0));
            result.setBaselineEndDate(baselineDates.get(baselineDates.size() - 1));
        }
        if (!recentDates.isEmpty()) {
            result.setRecentStartDate(recentDates.get(0));
            result.setRecentEndDate(recentDates.get(recentDates.size() - 1));
        }
        if (baselineDates.size() < MIN_DRIFT_WINDOW_DAYS || recentDates.size() < MIN_DRIFT_WINDOW_DAYS) {
            result.setStatus("INSUFFICIENT");
            result.setStatusLabel("样本不足");
            result.setNote("至少需要此前10个和近期10个正式快照日才能判断分布漂移；当前只展示前向表现。");
            return result;
        }

        Set<LocalDate> baselineSet = new HashSet<>(baselineDates);
        Set<LocalDate> recentSet = new HashSet<>(recentDates);
        List<QuantCandidateRankSnapshotEntity> baseline = filterDates(rows, baselineSet);
        List<QuantCandidateRankSnapshotEntity> recent = filterDates(rows, recentSet);
        List<BigDecimal> baselineScores = recommendationScores(baseline);
        List<BigDecimal> recentScores = recommendationScores(recent);
        BigDecimal baselineAverage = average(baselineScores);
        BigDecimal recentAverage = average(recentScores);
        BigDecimal scoreShift = subtract(recentAverage, baselineAverage);
        BigDecimal baselineStd = standardDeviation(baselineScores, baselineAverage);
        BigDecimal standardizedShift = standardizedShift(scoreShift, baselineStd);
        BigDecimal industryShift = distributionShift(industryCounts(baseline), baseline.size(),
                industryCounts(recent), recent.size());
        result.setBaselineAverageScore(baselineAverage);
        result.setRecentAverageScore(recentAverage);
        result.setRecommendationScoreShift(scoreShift);
        result.setScoreStandardizedShift(standardizedShift);
        result.setIndustryDistributionShiftPct(industryShift);

        int risk = scoreDriftRisk(scoreShift, standardizedShift);
        risk = Math.max(risk, industryShift == null ? 0
                : industryShift.compareTo(new BigDecimal("25")) >= 0 ? 2
                : industryShift.compareTo(new BigDecimal("15")) >= 0 ? 1 : 0);
        int factorCovered = 0;
        int factorMissing = 0;
        List<QuantCandidateRankSnapshotEntity> driftWindowRows = new ArrayList<>(baseline);
        driftWindowRows.addAll(recent);
        for (QuantCandidateRankSnapshotEntity row : driftWindowRows) {
            if (factorScores(row).isEmpty()) factorMissing++; else factorCovered++;
        }
        result.setFactorCoveredCount(factorCovered);
        result.setFactorMissingCount(factorMissing);
        for (String code : FACTOR_CODES) {
            CandidateForwardValidationVO.FactorDriftVO factor = factorDrift(code, baseline, recent);
            result.getFactors().add(factor);
            risk = Math.max(risk, driftRisk(factor.getStatus()));
        }
        result.setStatus(risk >= 2 ? "ALERT" : risk == 1 ? "WATCH" : "STABLE");
        result.setStatusLabel(risk >= 2 ? "漂移预警" : risk == 1 ? "继续观察" : "分布稳定");
        result.setNote(driftNote(result));
        return result;
    }

    private List<QuantCandidateRankSnapshotEntity> filterDates(
            List<QuantCandidateRankSnapshotEntity> rows, Set<LocalDate> dates) {
        List<QuantCandidateRankSnapshotEntity> result = new ArrayList<>();
        for (QuantCandidateRankSnapshotEntity row : rows) {
            if (dates.contains(row.getQuoteDate())) result.add(row);
        }
        return result;
    }

    private List<BigDecimal> recommendationScores(List<QuantCandidateRankSnapshotEntity> rows) {
        List<BigDecimal> result = new ArrayList<>();
        for (QuantCandidateRankSnapshotEntity row : rows) {
            BigDecimal value = row.getStableRecommendationScore() == null
                    ? row.getRawRecommendationScore() : row.getStableRecommendationScore();
            if (value != null) result.add(value);
        }
        return result;
    }

    private CandidateForwardValidationVO.FactorDriftVO factorDrift(
            String code, List<QuantCandidateRankSnapshotEntity> baseline,
            List<QuantCandidateRankSnapshotEntity> recent) {
        CandidateForwardValidationVO.FactorDriftVO result = new CandidateForwardValidationVO.FactorDriftVO();
        result.setFactorCode(code);
        result.setFactorName(factorName(code));
        List<FactorOutcome> baselineValues = factorOutcomes(baseline, code);
        List<FactorOutcome> recentValues = factorOutcomes(recent, code);
        result.setBaselineSampleCount(baselineValues.size());
        result.setRecentSampleCount(recentValues.size());
        result.setBaselineOutcomeSampleCount(outcomeSampleCount(baselineValues));
        result.setRecentOutcomeSampleCount(outcomeSampleCount(recentValues));
        result.setBaselineAverageScorePct(averageFactorScore(baselineValues));
        result.setRecentAverageScorePct(averageFactorScore(recentValues));
        result.setAverageScoreShiftPct(subtract(
                result.getRecentAverageScorePct(), result.getBaselineAverageScorePct()));
        result.setBaselineOutcomeRankIc(spearman(baselineValues));
        result.setRecentOutcomeRankIc(spearman(recentValues));
        result.setOutcomeRankIcChange(subtract(
                result.getRecentOutcomeRankIc(), result.getBaselineOutcomeRankIc()));

        if (baselineValues.isEmpty() || recentValues.isEmpty()) {
            result.setStatus("INSUFFICIENT");
            result.setNote(baselineValues.isEmpty() && recentValues.isEmpty()
                    ? "基线和近期快照均缺少该因子暴露，等待升级后样本积累"
                    : baselineValues.isEmpty() ? "基线快照缺少该因子暴露，等待形成可比窗口"
                    : "近期快照缺少该因子暴露，请检查快照留痕是否正常");
            return result;
        }
        int risk = result.getAverageScoreShiftPct() != null
                && result.getAverageScoreShiftPct().abs().compareTo(new BigDecimal("15")) >= 0 ? 2
                : result.getAverageScoreShiftPct() != null
                && result.getAverageScoreShiftPct().abs().compareTo(new BigDecimal("10")) >= 0 ? 1 : 0;
        if (result.getRecentOutcomeRankIc() != null) {
            if (result.getRecentOutcomeRankIc().compareTo(new BigDecimal("-0.10")) <= 0
                    || result.getOutcomeRankIcChange() != null
                    && result.getOutcomeRankIcChange().compareTo(new BigDecimal("-0.20")) <= 0) risk = 2;
            else if (result.getOutcomeRankIcChange() != null
                    && result.getOutcomeRankIcChange().compareTo(new BigDecimal("-0.10")) <= 0) risk = Math.max(risk, 1);
        }
        result.setStatus(risk >= 2 ? "ALERT" : risk == 1 ? "WATCH" : "STABLE");
        result.setNote(result.getRecentOutcomeRankIc() == null
                ? "真实5日超额样本不足，当前仅判断因子暴露分布"
                : risk >= 2 ? "近期暴露或真实收益排序关系明显恶化"
                : risk == 1 ? "近期暴露或收益排序关系发生变化"
                : "近期暴露及真实收益排序关系未见明显恶化");
        return result;
    }

    private List<FactorOutcome> factorOutcomes(List<QuantCandidateRankSnapshotEntity> rows, String code) {
        List<FactorOutcome> result = new ArrayList<>();
        for (QuantCandidateRankSnapshotEntity row : rows) {
            BigDecimal score = factorScores(row).get(code);
            if (score != null) result.add(new FactorOutcome(score, row.getForward5ExcessPct()));
        }
        return result;
    }

    private Map<String, BigDecimal> factorScores(QuantCandidateRankSnapshotEntity row) {
        if (row == null || row.getFactorScoreJson() == null || row.getFactorScoreJson().trim().isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            JSONObject object = JSON.parseObject(row.getFactorScoreJson());
            Map<String, BigDecimal> result = new LinkedHashMap<>();
            for (String code : FACTOR_CODES) {
                BigDecimal value = object.getBigDecimal(code);
                if (value != null) result.put(code, value);
            }
            return result;
        } catch (RuntimeException exception) {
            return Collections.emptyMap();
        }
    }

    private BigDecimal averageFactorScore(List<FactorOutcome> values) {
        List<BigDecimal> scores = new ArrayList<>();
        for (FactorOutcome value : values) scores.add(value.score);
        return average(scores);
    }

    private int outcomeSampleCount(List<FactorOutcome> values) {
        int count = 0;
        for (FactorOutcome value : values) if (value.outcome != null) count++;
        return count;
    }

    private BigDecimal spearman(List<FactorOutcome> values) {
        List<FactorOutcome> complete = new ArrayList<>();
        for (FactorOutcome value : values) if (value.outcome != null) complete.add(value);
        if (complete.size() < MIN_FACTOR_OUTCOME_SAMPLES) return null;
        double[] scores = new double[complete.size()];
        double[] outcomes = new double[complete.size()];
        for (int index = 0; index < complete.size(); index++) {
            scores[index] = complete.get(index).score.doubleValue();
            outcomes[index] = complete.get(index).outcome.doubleValue();
        }
        double[] scoreRanks = ranks(scores);
        double[] outcomeRanks = ranks(outcomes);
        double correlation = pearson(scoreRanks, outcomeRanks);
        return Double.isNaN(correlation) ? null : decimal(correlation);
    }

    private double[] ranks(double[] values) {
        Integer[] order = new Integer[values.length];
        for (int index = 0; index < values.length; index++) order[index] = index;
        Arrays.sort(order, Comparator.comparingDouble(index -> values[index]));
        double[] ranks = new double[values.length];
        int from = 0;
        while (from < order.length) {
            int to = from;
            while (to + 1 < order.length && Double.compare(values[order[to + 1]], values[order[from]]) == 0) to++;
            double rank = (from + to + 2) / 2D;
            for (int index = from; index <= to; index++) ranks[order[index]] = rank;
            from = to + 1;
        }
        return ranks;
    }

    private double pearson(double[] left, double[] right) {
        double leftMean = Arrays.stream(left).average().orElse(0D);
        double rightMean = Arrays.stream(right).average().orElse(0D);
        double numerator = 0D, leftSquare = 0D, rightSquare = 0D;
        for (int index = 0; index < left.length; index++) {
            double x = left[index] - leftMean;
            double y = right[index] - rightMean;
            numerator += x * y;
            leftSquare += x * x;
            rightSquare += y * y;
        }
        double denominator = Math.sqrt(leftSquare * rightSquare);
        return denominator == 0D ? Double.NaN : numerator / denominator;
    }

    private BigDecimal distributionShift(Map<String, Integer> baseline, int baselineTotal,
                                         Map<String, Integer> recent, int recentTotal) {
        if (baselineTotal == 0 || recentTotal == 0) return null;
        Set<String> names = new HashSet<>(baseline.keySet());
        names.addAll(recent.keySet());
        double distance = 0D;
        for (String name : names) {
            double left = baseline.getOrDefault(name, 0) * 1D / baselineTotal;
            double right = recent.getOrDefault(name, 0) * 1D / recentTotal;
            distance += Math.abs(left - right);
        }
        return decimal(distance * 50D);
    }

    private BigDecimal average(List<BigDecimal> values) {
        if (values == null || values.isEmpty()) return null;
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal value : values) total = total.add(value);
        return total.divide(BigDecimal.valueOf(values.size()), 4, RoundingMode.HALF_UP);
    }

    private BigDecimal standardDeviation(List<BigDecimal> values, BigDecimal average) {
        if (values == null || values.size() < 2 || average == null) return null;
        double total = 0D;
        for (BigDecimal value : values) {
            double delta = value.doubleValue() - average.doubleValue();
            total += delta * delta;
        }
        return decimal(Math.sqrt(total / (values.size() - 1)));
    }

    private BigDecimal standardizedShift(BigDecimal shift, BigDecimal standardDeviation) {
        if (shift == null || standardDeviation == null || standardDeviation.signum() == 0) return null;
        return shift.divide(standardDeviation, 4, RoundingMode.HALF_UP);
    }

    private BigDecimal subtract(BigDecimal left, BigDecimal right) {
        return left == null || right == null ? null : left.subtract(right).setScale(4, RoundingMode.HALF_UP);
    }

    private int scoreDriftRisk(BigDecimal scoreShift, BigDecimal standardizedShift) {
        if (standardizedShift != null) {
            if (standardizedShift.abs().compareTo(BigDecimal.ONE) >= 0) return 2;
            if (standardizedShift.abs().compareTo(new BigDecimal("0.50")) >= 0) return 1;
        }
        if (scoreShift != null && scoreShift.abs().compareTo(BigDecimal.TEN) >= 0) return 2;
        if (scoreShift != null && scoreShift.abs().compareTo(new BigDecimal("5")) >= 0) return 1;
        return 0;
    }

    private int driftRisk(String status) {
        return "ALERT".equals(status) ? 2 : "WATCH".equals(status) ? 1 : 0;
    }

    private String driftNote(CandidateForwardValidationVO.DriftSummaryVO result) {
        String prefix = "近期" + result.getRecentWindowDays() + "个快照日对比此前"
                + result.getBaselineWindowDays() + "日：推荐分均值变化"
                + signed(result.getRecommendationScoreShift()) + "分，行业分布变化"
                + percent(result.getIndustryDistributionShiftPct()) + "。";
        String factorCoverage = result.getFactorMissingCount() > 0
                ? "旧快照中有" + result.getFactorMissingCount() + "条缺少因子暴露，因子漂移结论会随新样本逐步完善。"
                : "六因子暴露快照覆盖完整。";
        if ("ALERT".equals(result.getStatus())) return prefix + "已触发漂移预警，先复核数据、行业偏移和因子衰减。" + factorCoverage;
        if ("WATCH".equals(result.getStatus())) return prefix + "存在中等变化，继续观察且暂不据此调参。" + factorCoverage;
        return prefix + "未发现达到阈值的明显漂移。" + factorCoverage;
    }

    private String signed(BigDecimal value) {
        if (value == null) return "--";
        return (value.signum() > 0 ? "+" : "") + value.setScale(2, RoundingMode.HALF_UP);
    }

    private String percent(BigDecimal value) {
        return value == null ? "--" : value.setScale(2, RoundingMode.HALF_UP) + "%";
    }

    private String factorName(String code) {
        if ("TREND".equals(code)) return "趋势";
        if ("MOMENTUM".equals(code)) return "动量";
        if ("VOLUME".equals(code)) return "量价";
        if ("RISK".equals(code)) return "波动风险";
        if ("STABILITY".equals(code)) return "走势稳定性";
        if ("FUNDAMENTAL".equals(code)) return "基本面";
        return code;
    }

    private CandidateForwardValidationVO.HorizonSummaryVO summarize(List<QuantCandidateRankSnapshotEntity> rows, int horizon) {
        CandidateForwardValidationVO.HorizonSummaryVO summary = new CandidateForwardValidationVO.HorizonSummaryVO();
        summary.setHoldingDays(horizon);
        int count = 0, hit = 0, industryBenchmark = 0;
        double stockTotal = 0, benchmarkTotal = 0, excessTotal = 0;
        for (QuantCandidateRankSnapshotEntity row : rows) {
            BigDecimal excess = value(row, horizon, 2);
            BigDecimal stock = value(row, horizon, 0);
            BigDecimal benchmark = value(row, horizon, 1);
            if (excess == null || stock == null || benchmark == null) continue;
            count++;
            stockTotal += stock.doubleValue();
            benchmarkTotal += benchmark.doubleValue();
            excessTotal += excess.doubleValue();
            if (excess.signum() > 0) hit++;
            if ("INDUSTRY".equalsIgnoreCase(benchmarkType(row, horizon))) industryBenchmark++;
        }
        summary.setSampleCount(count);
        summary.setPendingCount(Math.max(0, rows.size() - count));
        summary.setMaturityPct(rows.isEmpty() ? BigDecimal.ZERO : decimal(count * 100.0 / rows.size()));
        summary.setMinimumSampleCount(MIN_HORIZON_SAMPLES);
        summary.setRemainingToMinimumCount(Math.max(0, MIN_HORIZON_SAMPLES - count));
        summary.setSampleQualified(count >= MIN_HORIZON_SAMPLES);
        if (count > 0) {
            summary.setHitRatePct(decimal(hit * 100.0 / count));
            summary.setAverageReturnPct(decimal(stockTotal / count));
            summary.setAverageBenchmarkPct(decimal(benchmarkTotal / count));
            summary.setAverageExcessPct(decimal(excessTotal / count));
            summary.setIndustryBenchmarkRatePct(decimal(industryBenchmark * 100.0 / count));
        }
        summary.setEvidenceStatus(count < MIN_HORIZON_SAMPLES ? "INSUFFICIENT" : excessTotal > 0 && hit * 2 >= count ? "POSITIVE" : "WEAK");
        return summary;
    }

    private void fillDailyAndConcentration(CandidateForwardValidationVO result,
                                            Map<LocalDate, List<QuantCandidateRankSnapshotEntity>> byDate) {
        List<CandidateForwardValidationVO.DailyTrendVO> trends = new ArrayList<>();
        double total = 0, maximum = 0;
        for (Map.Entry<LocalDate, List<QuantCandidateRankSnapshotEntity>> entry : byDate.entrySet()) {
            List<QuantCandidateRankSnapshotEntity> rows = entry.getValue();
            int industryMax = industryCounts(rows).values().stream().max(Integer::compareTo).orElse(0);
            double concentration = industryMax * 100.0 / Math.max(rows.size(), 1);
            total += concentration;
            maximum = Math.max(maximum, concentration);
            CandidateForwardValidationVO.HorizonSummaryVO h5 = summarize(rows, 5);
            CandidateForwardValidationVO.HorizonSummaryVO h10 = summarize(rows, 10);
            CandidateForwardValidationVO.HorizonSummaryVO h20 = summarize(rows, 20);
            CandidateForwardValidationVO.DailyTrendVO trend = new CandidateForwardValidationVO.DailyTrendVO();
            trend.setQuoteDate(entry.getKey());
            trend.setSampleCount(rows.size());
            trend.setForward5HitRatePct(h5.getHitRatePct());
            trend.setForward5AverageExcessPct(h5.getAverageExcessPct());
            trend.setForward10HitRatePct(h10.getHitRatePct());
            trend.setForward10AverageExcessPct(h10.getAverageExcessPct());
            trend.setForward20HitRatePct(h20.getHitRatePct());
            trend.setForward20AverageExcessPct(h20.getAverageExcessPct());
            trend.setIndustryConcentrationPct(decimal(concentration));
            trends.add(trend);
        }
        result.setAverageIndustryConcentrationPct(decimal(total / Math.max(byDate.size(), 1)));
        result.setMaximumIndustryConcentrationPct(decimal(maximum));
        result.setDailyTrends(new ArrayList<>(trends.subList(Math.max(0, trends.size() - 60), trends.size())));
    }

    private void fillTwoWeekTrial(CandidateForwardValidationVO result,
                                  Map<LocalDate, List<QuantCandidateRankSnapshotEntity>> byDate) {
        if (byDate.isEmpty()) {
            result.getTwoWeekTrial().setNote("尚无正式候选快照，无法建立两周观察篮子。");
            result.getLatestCompletedTwoWeekTrial().setNote("尚无已完成的两周观察结果。");
            return;
        }
        List<LocalDate> dates = new ArrayList<>(byDate.keySet());
        Collections.sort(dates);
        LocalDate currentDate = dates.get(dates.size() - 1);
        List<QuantCandidateRankSnapshotEntity> currentRows = selectTrialRows(byDate.get(currentDate));

        LocalDate completedDate = null;
        List<QuantCandidateRankSnapshotEntity> completedRows = Collections.emptyList();
        for (int index = dates.size() - 2; index >= 0; index--) {
            LocalDate date = dates.get(index);
            List<QuantCandidateRankSnapshotEntity> candidateRows = selectTrialRows(byDate.get(date));
            if (!candidateRows.isEmpty() && candidateRows.stream().allMatch(this::tenDayMatured)) {
                completedDate = date;
                completedRows = candidateRows;
                break;
            }
        }

        Set<Long> securityIds = new LinkedHashSet<>();
        currentRows.stream().map(QuantCandidateRankSnapshotEntity::getSecurityId)
                .filter(Objects::nonNull).forEach(securityIds::add);
        completedRows.stream().map(QuantCandidateRankSnapshotEntity::getSecurityId)
                .filter(Objects::nonNull).forEach(securityIds::add);
        Map<Long, QuantSecurityEntity> securities = loadSecurities(securityIds);
        result.setTwoWeekTrial(buildTwoWeekTrial(currentDate, currentRows, securities));
        if (completedDate == null) {
            result.getLatestCompletedTwoWeekTrial().setNote("尚无完整满10个交易日的跨行业观察结果。");
        } else {
            CandidateForwardValidationVO.TwoWeekTrialVO completed =
                    buildTwoWeekTrial(completedDate, completedRows, securities);
            completed.setNote("最近一期完整两周观察结果；仅用于检验推荐稳定性，不代表买入建议。");
            result.setLatestCompletedTwoWeekTrial(completed);
        }
    }

    private List<QuantCandidateRankSnapshotEntity> selectTrialRows(
            List<QuantCandidateRankSnapshotEntity> snapshotRows) {
        if (snapshotRows == null || snapshotRows.isEmpty()) return Collections.emptyList();
        List<QuantCandidateRankSnapshotEntity> latestRows = new ArrayList<>(snapshotRows);
        latestRows.sort(Comparator
                .comparing(QuantCandidateRankSnapshotEntity::getRankNo,
                        Comparator.nullsLast(Integer::compareTo))
                .thenComparing(QuantCandidateRankSnapshotEntity::getSnapshotId,
                        Comparator.nullsLast(Long::compareTo)));

        Set<String> selectedIndustries = new LinkedHashSet<>();
        Set<Long> selectedSecurityIds = new LinkedHashSet<>();
        List<QuantCandidateRankSnapshotEntity> selected = new ArrayList<>();
        for (QuantCandidateRankSnapshotEntity row : latestRows) {
            if (row.getSecurityId() == null || selectedSecurityIds.contains(row.getSecurityId())) continue;
            String industry = normalizedIndustry(row.getIndustryName());
            if (!selectedIndustries.add(industry)) continue;
            selectedSecurityIds.add(row.getSecurityId());
            selected.add(row);
            if (selected.size() >= TWO_WEEK_TRIAL_LIMIT) break;
        }
        return selected;
    }

    private CandidateForwardValidationVO.TwoWeekTrialVO buildTwoWeekTrial(
            LocalDate snapshotDate,
            List<QuantCandidateRankSnapshotEntity> selected,
            Map<Long, QuantSecurityEntity> securities) {
        CandidateForwardValidationVO.TwoWeekTrialVO trial = new CandidateForwardValidationVO.TwoWeekTrialVO();
        trial.setSnapshotDate(snapshotDate);
        if (selected.isEmpty()) {
            trial.setNote("最近正式快照缺少可识别标的，未建立两周观察篮子。");
            return trial;
        }

        int matured = 0;
        int hit = 0;
        double returnTotal = 0;
        double benchmarkTotal = 0;
        double excessTotal = 0;
        for (QuantCandidateRankSnapshotEntity row : selected) {
            QuantSecurityEntity security = securities.get(row.getSecurityId());
            CandidateForwardValidationVO.TwoWeekPositionVO position =
                    new CandidateForwardValidationVO.TwoWeekPositionVO();
            position.setSecurityId(row.getSecurityId());
            position.setSymbol(security == null ? null : security.getSymbol());
            position.setSecurityName(security == null ? "标的#" + row.getSecurityId() : security.getSecurityName());
            position.setIndustryName(normalizedIndustry(row.getIndustryName()));
            position.setRankNo(row.getRankNo());
            position.setEntryClose(row.getQuoteClose());
            position.setRecommendationScore(row.getStableRecommendationScore() == null
                    ? row.getRawRecommendationScore() : row.getStableRecommendationScore());
            position.setOutcomeTradeDate(row.getForward10TradeDate());
            position.setReturnPct(row.getForward10ReturnPct());
            position.setBenchmarkPct(row.getForward10BenchmarkPct());
            position.setExcessPct(row.getForward10ExcessPct());
            position.setBenchmarkType(row.getForward10BenchmarkType());
            boolean positionMatured = tenDayMatured(row);
            position.setStatus(positionMatured ? "MATURED" : "OBSERVING");
            if (positionMatured) {
                matured++;
                returnTotal += row.getForward10ReturnPct().doubleValue();
                benchmarkTotal += row.getForward10BenchmarkPct().doubleValue();
                excessTotal += row.getForward10ExcessPct().doubleValue();
                if (row.getForward10ExcessPct().signum() > 0) hit++;
            }
            trial.getPositions().add(position);
        }
        trial.setSelectedCount(trial.getPositions().size());
        trial.setIndustryCount((int) selected.stream().map(row -> normalizedIndustry(row.getIndustryName()))
                .distinct().count());
        trial.setMaturedCount(matured);
        trial.setMaturityPct(decimal(matured * 100.0 / trial.getSelectedCount()));
        if (matured > 0) {
            trial.setHitRatePct(decimal(hit * 100.0 / matured));
            trial.setAverageReturnPct(decimal(returnTotal / matured));
            trial.setAverageBenchmarkPct(decimal(benchmarkTotal / matured));
            trial.setAverageExcessPct(decimal(excessTotal / matured));
        }
        if (matured == trial.getSelectedCount()) {
            trial.setStatus("COMPLETED");
            trial.setNote("已按入选日收盘价完成10个交易日等权模拟持有；结果只用于前向观察，不代表买入建议。");
        } else if (matured > 0) {
            trial.setStatus("PARTIAL");
            trial.setNote("部分标的已到10个交易日目标日，其余标的继续等待完整行情回填。");
        } else {
            trial.setStatus("OBSERVING");
            trial.setNote("按最近正式候选快照建立跨行业观察篮子，固定持有10个交易日，不产生真实委托。");
        }
        return trial;
    }

    private boolean tenDayMatured(QuantCandidateRankSnapshotEntity row) {
        return row.getForward10ReturnPct() != null
                && row.getForward10BenchmarkPct() != null
                && row.getForward10ExcessPct() != null;
    }

    private Map<Long, QuantSecurityEntity> loadSecurities(Set<Long> securityIds) {
        if (quantMarketService == null || securityIds.isEmpty()) return Collections.emptyMap();
        try {
            List<QuantSecurityEntity> rows = quantMarketService.getSecurities(new ArrayList<>(securityIds));
            if (rows == null) return Collections.emptyMap();
            return rows.stream().filter(item -> item != null && item.getSecurityId() != null)
                    .collect(java.util.stream.Collectors.toMap(QuantSecurityEntity::getSecurityId,
                            item -> item, (first, second) -> first, LinkedHashMap::new));
        } catch (Exception exception) {
            log.warn("load two-week trial security metadata failed, keep security ids", exception);
            return Collections.emptyMap();
        }
    }

    private String normalizedIndustry(String industryName) {
        return industryName == null || industryName.trim().isEmpty() ? "行业待补充" : industryName.trim();
    }

    private void fillChallenger(CandidateForwardValidationVO result, List<QuantCandidateRankSnapshotEntity> rows) {
        CandidateForwardValidationVO.ChallengerSummaryVO challenger = result.getChallenger();
        int count = 0, hits = 0;
        double predictions = 0, actuals = 0;
        for (QuantCandidateRankSnapshotEntity row : rows) {
            if (row.getChallengerPredictionPct() == null || row.getForward20ExcessPct() == null) continue;
            count++;
            predictions += row.getChallengerPredictionPct().doubleValue();
            actuals += row.getForward20ExcessPct().doubleValue();
            if (row.getChallengerPredictionPct().signum() == row.getForward20ExcessPct().signum()) hits++;
            if (row.getChallengerModelVersion() != null) challenger.setModelVersion(row.getChallengerModelVersion());
        }
        challenger.setSampleCount(count);
        challenger.setAvailable(count > 0);
        if (count > 0) {
            challenger.setDirectionHitRatePct(decimal(hits * 100.0 / count));
            challenger.setAveragePredictionPct(decimal(predictions / count));
            challenger.setAverageActualExcessPct(decimal(actuals / count));
            challenger.setNote(count < 50 ? "挑战者前向样本不足50条，仅展示不下结论。" : "挑战者结果仅旁路对照，不影响正式候选排序。");
        } else {
            challenger.setNote("尚无挑战者预测样本；正式规则候选仍可独立完成前向验证。");
        }
    }

    private void fillConclusion(CandidateForwardValidationVO result) {
        CandidateForwardValidationVO.HorizonSummaryVO h20 = result.getHorizons().get(2);
        if (result.getSnapshotDays() < 20 || h20.getSampleCount() < 100) {
            result.setConclusion("样本积累中");
            result.setNote("至少积累20个正式快照日和100条20日成熟样本后再评价，当前结果不能用于调参。");
        } else if ("POSITIVE".equals(h20.getEvidenceStatus())) {
            result.setConclusion("阶段表现为正");
            result.setNote("20日平均超额和命中率达到阶段观察条件，仍需持续覆盖不同市场环境。");
        } else {
            result.setConclusion("阶段表现偏弱");
            result.setNote("20日真实超额或命中率未达到观察条件，先复核失效原因和行业集中度。");
        }
    }

    private void applyDriftConclusion(CandidateForwardValidationVO result) {
        CandidateForwardValidationVO.DriftSummaryVO drift = result.getDrift();
        if (drift == null || "INSUFFICIENT".equals(drift.getStatus())) return;
        if ("ALERT".equals(drift.getStatus())) {
            if (!"样本积累中".equals(result.getConclusion())) result.setConclusion("漂移预警");
            result.setNote(result.getNote() + " " + drift.getNote());
        } else if ("WATCH".equals(drift.getStatus())) {
            result.setNote(result.getNote() + " " + drift.getNote());
        }
    }

    private Map<String, Integer> reasonCounts(List<QuantCandidateRankSnapshotEntity> rows) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (QuantCandidateRankSnapshotEntity row : rows) {
            if (row.getInvalidationNote() == null) continue;
            for (String reason : row.getInvalidationNote().split("[；;、]")) {
                String value = reason.trim();
                if (!value.isEmpty()) counts.put(value, counts.getOrDefault(value, 0) + 1);
            }
        }
        return counts;
    }

    private Map<String, Integer> industryCounts(List<QuantCandidateRankSnapshotEntity> rows) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (QuantCandidateRankSnapshotEntity row : rows) {
            String name = row.getIndustryName();
            if (name == null || name.trim().isEmpty()) name = "行业待补充";
            counts.put(name, counts.getOrDefault(name, 0) + 1);
        }
        return counts;
    }

    private List<CandidateForwardValidationVO.NamedCountVO> namedCounts(Map<String, Integer> counts, int total, int limit) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(counts.entrySet());
        entries.sort(Map.Entry.comparingByValue(Comparator.reverseOrder()));
        List<CandidateForwardValidationVO.NamedCountVO> result = new ArrayList<>();
        for (int index = 0; index < Math.min(limit, entries.size()); index++) {
            Map.Entry<String, Integer> entry = entries.get(index);
            CandidateForwardValidationVO.NamedCountVO item = new CandidateForwardValidationVO.NamedCountVO();
            item.setName(entry.getKey());
            item.setCount(entry.getValue());
            item.setRatioPct(decimal(entry.getValue() * 100.0 / Math.max(total, 1)));
            result.add(item);
        }
        return result;
    }

    private BigDecimal value(QuantCandidateRankSnapshotEntity row, int horizon, int kind) {
        if (horizon == 5) return kind == 0 ? row.getForward5ReturnPct() : kind == 1 ? row.getForward5BenchmarkPct() : row.getForward5ExcessPct();
        if (horizon == 10) return kind == 0 ? row.getForward10ReturnPct() : kind == 1 ? row.getForward10BenchmarkPct() : row.getForward10ExcessPct();
        return kind == 0 ? row.getForward20ReturnPct() : kind == 1 ? row.getForward20BenchmarkPct() : row.getForward20ExcessPct();
    }

    private String benchmarkType(QuantCandidateRankSnapshotEntity row, int horizon) {
        return horizon == 5 ? row.getForward5BenchmarkType() : horizon == 10 ? row.getForward10BenchmarkType() : row.getForward20BenchmarkType();
    }

    private BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP);
    }

    private BigDecimal ratePct(int count, int total) {
        return total <= 0 ? BigDecimal.ZERO : decimal(count * 100D / total);
    }

    static class ManualReviewContext {
        private boolean storageAvailable = true;
        private String note;
        private final Map<String, QuantCandidateManualReviewEntity> reviews = new HashMap<>();
    }

    private static class FactorOutcome {
        private final BigDecimal score;
        private final BigDecimal outcome;

        private FactorOutcome(BigDecimal score, BigDecimal outcome) {
            this.score = score;
            this.outcome = outcome;
        }
    }

    private static class MatchedManualReview {
        private final String status;
        private final QuantCandidateRankSnapshotEntity row;

        private MatchedManualReview(String status, QuantCandidateRankSnapshotEntity row) {
            this.status = status;
            this.row = row;
        }
    }

    private class ManualReviewAccumulator {
        private final String status;
        private int reviewedCount;
        private final Map<Integer, HorizonAccumulator> horizons = new LinkedHashMap<>();

        private ManualReviewAccumulator(String status) {
            this.status = status;
            horizons.put(5, new HorizonAccumulator());
            horizons.put(10, new HorizonAccumulator());
            horizons.put(20, new HorizonAccumulator());
        }

        private void add(QuantCandidateRankSnapshotEntity row) {
            reviewedCount++;
            for (Integer horizon : horizons.keySet()) {
                horizons.get(horizon).add(value(row, horizon, 2));
            }
        }

        private CandidateForwardValidationVO.ManualReviewStatusOutcomeVO toVO() {
            CandidateForwardValidationVO.ManualReviewStatusOutcomeVO vo =
                    new CandidateForwardValidationVO.ManualReviewStatusOutcomeVO();
            vo.setReviewStatus(status);
            vo.setReviewStatusLabel(reviewStatusLabel(status));
            vo.setReviewedCount(reviewedCount);
            HorizonAccumulator h5 = horizons.get(5);
            vo.setForward5SampleCount(h5.sampleCount);
            vo.setForward5HitRatePct(h5.hitRatePct());
            vo.setForward5AverageExcessPct(h5.averageExcessPct());
            HorizonAccumulator h10 = horizons.get(10);
            vo.setForward10SampleCount(h10.sampleCount);
            vo.setForward10HitRatePct(h10.hitRatePct());
            vo.setForward10AverageExcessPct(h10.averageExcessPct());
            HorizonAccumulator h20 = horizons.get(20);
            vo.setForward20SampleCount(h20.sampleCount);
            vo.setForward20HitRatePct(h20.hitRatePct());
            vo.setForward20AverageExcessPct(h20.averageExcessPct());
            return vo;
        }
    }

    private class HorizonAccumulator {
        private int sampleCount;
        private int hitCount;
        private double excessTotal;

        private void add(BigDecimal excess) {
            if (excess == null) return;
            sampleCount++;
            excessTotal += excess.doubleValue();
            if (excess.signum() > 0) hitCount++;
        }

        private BigDecimal hitRatePct() {
            return sampleCount == 0 ? null : decimal(hitCount * 100D / sampleCount);
        }

        private BigDecimal averageExcessPct() {
            return sampleCount == 0 ? null : decimal(excessTotal / sampleCount);
        }
    }
}
