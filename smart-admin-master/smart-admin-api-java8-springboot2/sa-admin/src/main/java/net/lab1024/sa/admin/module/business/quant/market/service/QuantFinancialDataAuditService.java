package net.lab1024.sa.admin.module.business.quant.market.service;

import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantFinancialMetricDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantFinancialIndustryCoverageDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialDataAuditVO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/** 为因子验证和参数推荐提供统一的财务数据质量审计口径。 */
@Service
@Slf4j
public class QuantFinancialDataAuditService {

    public static final int FRESHNESS_MAX_AGE_DAYS = 450;
    public static final int TOTAL_FIELD_COUNT = 7;
    public static final int MINIMUM_COMPLETE_FIELD_COUNT = 5;
    public static final BigDecimal MINIMUM_COVERAGE_PCT = new BigDecimal("70.00");
    private static final int WEAK_INDUSTRY_LIMIT = 8;

    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantFinancialMetricDao financialMetricDao;

    public QuantFinancialDataAuditVO audit(LocalDate cutoffDate) {
        LocalDate effectiveCutoffDate = cutoffDate == null ? LocalDate.now() : cutoffDate;
        QuantFinancialDataAuditVO result = base(effectiveCutoffDate);
        List<String> failedChecks = result.getFailedChecks();
        int listed = readInt("listedStocks", () -> securityDao.countListedSecurities("STOCK"), failedChecks);
        int usable = readInt("usableStocks", () -> financialMetricDao
                .countUsableStockSecurities(effectiveCutoffDate), failedChecks);
        int fresh = readInt("freshStocks", () -> financialMetricDao.countFreshUsableStockSecurities(
                effectiveCutoffDate, result.getFreshnessCutoffDate()), failedChecks);
        int complete = readInt("completeStocks", () -> financialMetricDao
                .countCompleteStockSecurities(effectiveCutoffDate), failedChecks);
        int populatedFields = readInt("populatedFields", () -> financialMetricDao
                .sumLatestPopulatedFields(effectiveCutoffDate), failedChecks);
        List<QuantFinancialIndustryCoverageDTO> industries = readList("industryCoverage", () -> financialMetricDao
                .selectIndustryFinancialCoverage(effectiveCutoffDate), failedChecks);

        result.setListedStockCount(listed);
        result.setUsableStockCount(usable);
        result.setUsableCoveragePct(percentage(usable, listed));
        result.setFreshStockCount(fresh);
        result.setFreshCoveragePct(percentage(fresh, listed));
        result.setCompleteStockCount(complete);
        result.setCompleteCoveragePct(percentage(complete, listed));
        result.setAverageFieldCompletenessPct(percentage(populatedFields, listed * TOTAL_FIELD_COUNT));
        decorateIndustries(result, industries);
        decorateConclusion(result, failedChecks);
        return result;
    }

    private int readInt(String check, Supplier<Integer> query, List<String> failedChecks) {
        Integer value = read(check, query, failedChecks);
        return nonNegative(value);
    }

    private List<QuantFinancialIndustryCoverageDTO> readList(String check,
                                                               Supplier<List<QuantFinancialIndustryCoverageDTO>> query,
                                                               List<String> failedChecks) {
        List<QuantFinancialIndustryCoverageDTO> value = read(check, query, failedChecks);
        return value == null ? Collections.emptyList() : value;
    }

    /** 连接池短暂断开时重试一次；失败后保留已读取的其它指标并显式标记失败项。 */
    private <T> T read(String check, Supplier<T> query, List<String> failedChecks) {
        RuntimeException last = null;
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                return query.get();
            } catch (RuntimeException exception) {
                last = exception;
                if (attempt == 1) {
                    log.warn("financial audit query failed, retrying once, check={}", check, exception);
                }
            }
        }
        failedChecks.add(check);
        log.warn("financial audit query unavailable, check={}", check, last);
        return null;
    }

    private QuantFinancialDataAuditVO base(LocalDate cutoffDate) {
        QuantFinancialDataAuditVO result = new QuantFinancialDataAuditVO();
        result.setCutoffDate(cutoffDate);
        result.setFreshnessMaxAgeDays(FRESHNESS_MAX_AGE_DAYS);
        result.setFreshnessCutoffDate(cutoffDate.minusDays(FRESHNESS_MAX_AGE_DAYS));
        result.setTotalFieldCount(TOTAL_FIELD_COUNT);
        result.setMinimumCompleteFieldCount(MINIMUM_COMPLETE_FIELD_COUNT);
        result.setMinimumIndustryCoveragePct(MINIMUM_COVERAGE_PCT);
        return result;
    }

    private void decorateIndustries(QuantFinancialDataAuditVO result,
                                    List<QuantFinancialIndustryCoverageDTO> source) {
        List<QuantFinancialDataAuditVO.IndustryCoverageVO> weak = new ArrayList<>();
        int classifiedStocks = 0;
        int qualifiedIndustries = 0;
        int auditedIndustries = 0;
        if (source != null) {
            for (QuantFinancialIndustryCoverageDTO item : source) {
                if (item == null || nonNegative(item.getListedStockCount()) == 0) continue;
                auditedIndustries++;
                int listed = nonNegative(item.getListedStockCount());
                int usable = nonNegative(item.getUsableStockCount());
                classifiedStocks += listed;
                BigDecimal coverage = percentage(usable, listed);
                if (coverage.compareTo(MINIMUM_COVERAGE_PCT) >= 0) {
                    qualifiedIndustries++;
                } else {
                    QuantFinancialDataAuditVO.IndustryCoverageVO row =
                            new QuantFinancialDataAuditVO.IndustryCoverageVO();
                    row.setIndustryName(item.getIndustryName());
                    row.setListedStockCount(listed);
                    row.setUsableStockCount(usable);
                    row.setUsableCoveragePct(coverage);
                    weak.add(row);
                }
            }
        }
        weak.sort(Comparator.comparing(QuantFinancialDataAuditVO.IndustryCoverageVO::getUsableCoveragePct)
                .thenComparing(QuantFinancialDataAuditVO.IndustryCoverageVO::getListedStockCount,
                        Comparator.reverseOrder()));
        if (weak.size() > WEAK_INDUSTRY_LIMIT) weak = new ArrayList<>(weak.subList(0, WEAK_INDUSTRY_LIMIT));
        result.setClassifiedStockCount(classifiedStocks);
        result.setClassifiedStockCoveragePct(percentage(classifiedStocks, result.getListedStockCount()));
        result.setAuditedIndustryCount(auditedIndustries);
        result.setQualifiedIndustryCount(qualifiedIndustries);
        result.setQualifiedIndustryCoveragePct(percentage(qualifiedIndustries, auditedIndustries));
        result.setWeakIndustries(weak);
    }

    private void decorateConclusion(QuantFinancialDataAuditVO result, List<String> failedChecks) {
        if (failedChecks != null && !failedChecks.isEmpty()
                && failedChecks.stream().anyMatch(check -> !"industryCoverage".equals(check))) {
            result.setStatus("ERROR");
            result.setNote("财务质量审计部分核心查询失败，不能确认完整覆盖；已保留成功读取的指标，基本面搜索继续冻结。失败项："
                    + String.join("、", failedChecks) + "。");
            return;
        }
        if (result.getUsableCoveragePct().compareTo(MINIMUM_COVERAGE_PCT) < 0) {
            result.setStatus("INSUFFICIENT");
            result.setNote("有效财务覆盖未达到70%，基本面搜索继续冻结；同时保留新鲜度、字段和行业审计供补齐定位。");
            return;
        }
        boolean qualityReady = result.getFreshCoveragePct().compareTo(MINIMUM_COVERAGE_PCT) >= 0
                && result.getCompleteCoveragePct().compareTo(MINIMUM_COVERAGE_PCT) >= 0
                && result.getQualifiedIndustryCoveragePct().compareTo(MINIMUM_COVERAGE_PCT) >= 0;
        boolean industryReadFailed = failedChecks != null && failedChecks.contains("industryCoverage");
        result.setStatus(qualityReady && !industryReadFailed ? "AVAILABLE" : "PARTIAL");
        result.setNote(qualityReady && !industryReadFailed
                ? "有效覆盖、新鲜度、字段完整度和行业分布均达到审计门槛。"
                : industryReadFailed
                    ? "有效财务覆盖、新鲜度和字段完整度已读取，但行业聚合暂不可用，基本面结果需谨慎解释。"
                    : "有效覆盖已达标，但新鲜度、字段完整度或行业分布仍不均衡，基本面结果需谨慎解释。");
    }

    private BigDecimal percentage(int numerator, int denominator) {
        if (denominator <= 0) return BigDecimal.ZERO.setScale(2);
        return BigDecimal.valueOf(Math.max(0, numerator)).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    private int nonNegative(Integer value) {
        return value == null ? 0 : Math.max(0, value);
    }
}
