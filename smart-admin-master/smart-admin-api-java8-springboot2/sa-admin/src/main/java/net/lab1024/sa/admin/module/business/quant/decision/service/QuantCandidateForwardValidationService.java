package net.lab1024.sa.admin.module.business.quant.decision.service;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantCandidateRankSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantCandidateRankSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateForwardValidationVO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Slf4j
@Service
public class QuantCandidateForwardValidationService {

    @Resource
    private QuantCandidateRankSnapshotDao snapshotDao;

    public CandidateForwardValidationVO summary(String securityType, Integer lookbackDays) {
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
        result.setSelectedCount(rows.size());
        if (rows.isEmpty()) {
            result.setConclusion("等待正式样本");
            result.setNote("当前区间没有系统正式候选快照。请确认18:00快照任务已启用，且收盘日K覆盖率不低于90%。");
            return result;
        }

        Map<LocalDate, List<QuantCandidateRankSnapshotEntity>> byDate = new LinkedHashMap<>();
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
        fillChallenger(result, rows);
        fillConclusion(result);
        return result;
    }

    private String normalizeType(String value) {
        String type = value == null ? "STOCK" : value.trim().toUpperCase(Locale.ROOT);
        return Arrays.asList("STOCK", "ETF", "ALL").contains(type) ? type : "STOCK";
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
        if (count > 0) {
            summary.setHitRatePct(decimal(hit * 100.0 / count));
            summary.setAverageReturnPct(decimal(stockTotal / count));
            summary.setAverageBenchmarkPct(decimal(benchmarkTotal / count));
            summary.setAverageExcessPct(decimal(excessTotal / count));
            summary.setIndustryBenchmarkRatePct(decimal(industryBenchmark * 100.0 / count));
        }
        summary.setEvidenceStatus(count < 50 ? "INSUFFICIENT" : excessTotal > 0 && hit * 2 >= count ? "POSITIVE" : "WEAK");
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
}