package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantPatternManualReviewDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantPatternManualReviewEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.QuantPatternManualReviewSaveForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternAnalysisVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternManualReviewBackfillVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternManualReviewVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantPatternManualReviewSummaryVO;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 保存K线形态人工复核留痕，供后续T+5/T+10/T+20真实表现回填。 */
@Service
public class QuantPatternManualReviewService {

    private static final int DEFAULT_MIN_MATURED20 = 10;
    private static final int DEFAULT_MIN_SAMPLE = 10;
    private static final BigDecimal POSITIVE_HIT_RATE_THRESHOLD = new BigDecimal("55");
    private static final BigDecimal RISK_HIT_RATE_THRESHOLD = new BigDecimal("45");

    @Resource
    private QuantPatternManualReviewDao manualReviewDao;
    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;

    public ResponseDTO<QuantPatternManualReviewVO> save(QuantPatternManualReviewSaveForm form) {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) {
            return ResponseDTO.ok(QuantPatternManualReviewVO.unavailable("未获取到登录用户，无法保存K线复核留痕。"));
        }
        return saveForEmployee(employeeId, form, "MANUAL", null, null);
    }

    /** 自动样本任务使用的保存入口，不依赖HTTP请求上下文。 */
    public ResponseDTO<QuantPatternManualReviewVO> saveForEmployee(Long employeeId,
            QuantPatternManualReviewSaveForm form, String reviewSource, Long sampleTaskId, String sampleStrata) {
        if (employeeId == null || form == null || form.getAnalysis() == null) {
            return ResponseDTO.ok(QuantPatternManualReviewVO.unavailable("缺少用户或形态研判结果，无法保存留痕。"));
        }
        QuantPatternManualReviewEntity entity = buildEntity(employeeId, form);
        entity.setReviewSource(StringUtils.defaultIfBlank(reviewSource, "MANUAL"));
        entity.setSampleTaskId(sampleTaskId == null ? 0L : sampleTaskId);
        entity.setSampleStrata(sampleStrata);
        try {
            manualReviewDao.upsert(entity);
        } catch (RuntimeException exception) {
            return ResponseDTO.ok(QuantPatternManualReviewVO.unavailable(
                    "K线形态复核留痕表不可用或写入失败，请先执行V50 SQL：" + exception.getMessage()));
        }
        QuantPatternManualReviewVO vo = toVO(entity);
        vo.setMessage("已保存K线形态复核留痕，后续可用于T+5/T+10/T+20真实表现回填。");
        return ResponseDTO.ok(vo);
    }

    /** 回填当前用户已留痕形态的T+5、T+10、T+20真实表现。 */
    public ResponseDTO<QuantPatternManualReviewBackfillVO> backfillForward(Integer limit) {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) {
            return ResponseDTO.ok(QuantPatternManualReviewBackfillVO.unavailable("未获取到登录用户，无法回填K线复核表现。"));
        }
        int safeLimit = Math.max(1, Math.min(limit == null ? 100 : limit, 500));
        List<QuantPatternManualReviewEntity> rows;
        try {
            rows = manualReviewDao.selectPendingForward(employeeId, safeLimit);
        } catch (RuntimeException exception) {
            return ResponseDTO.ok(QuantPatternManualReviewBackfillVO.unavailable(
                    "K线形态复核留痕前向字段不可用，请先执行V50和V51 SQL：" + exception.getMessage()));
        }
        QuantPatternManualReviewBackfillVO result = new QuantPatternManualReviewBackfillVO();
        result.setScannedCount(rows.size());
        for (QuantPatternManualReviewEntity row : rows) {
            try {
                List<QuantDailyQuoteEntity> quotes = dailyQuoteDao.selectList(
                        new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                                .eq(QuantDailyQuoteEntity::getSecurityId, row.getSecurityId())
                                .eq(QuantDailyQuoteEntity::getAdjustType, StringUtils.defaultIfBlank(row.getAdjustType(), "forward"))
                                .ge(QuantDailyQuoteEntity::getTradeDate, row.getAnalysisDate())
                                .orderByAsc(QuantDailyQuoteEntity::getTradeDate)
                                .last("LIMIT 25"));
                if (!applyForwardOutcome(row, quotes)) {
                    result.setSkippedCount(result.getSkippedCount() + 1);
                    appendNote(result, row.getSymbol() + " " + row.getAnalysisDate() + " 缺少有效基准收盘价，暂未回填。");
                    continue;
                }
                row.setForwardUpdateTime(LocalDateTime.now());
                row.setUpdateTime(row.getForwardUpdateTime());
                manualReviewDao.updateForwardOutcome(row);
                result.setUpdatedCount(result.getUpdatedCount() + 1);
                if (Boolean.TRUE.equals(row.getForward5MaturedFlag())) result.setMatured5Count(result.getMatured5Count() + 1);
                if (Boolean.TRUE.equals(row.getForward10MaturedFlag())) result.setMatured10Count(result.getMatured10Count() + 1);
                if (Boolean.TRUE.equals(row.getForward20MaturedFlag())) result.setMatured20Count(result.getMatured20Count() + 1);
                if (!Boolean.TRUE.equals(row.getForward20MaturedFlag())) result.setPendingCount(result.getPendingCount() + 1);
            } catch (RuntimeException exception) {
                result.setSkippedCount(result.getSkippedCount() + 1);
                appendNote(result, row.getSymbol() + " 回填失败：" + exception.getMessage());
            }
        }
        result.setMessage("已扫描" + result.getScannedCount() + "条K线形态复核留痕，更新"
                + result.getUpdatedCount() + "条；T+20成熟" + result.getMatured20Count() + "条。");
        return ResponseDTO.ok(result);
    }

    /** 汇总当前用户已保存的形态复核留痕前向表现。 */
    public ResponseDTO<QuantPatternManualReviewSummaryVO> summary(Integer limit) {
        return summary(limit, null, null, null, null, null, null, false, false);
    }

    /** 汇总当前用户已保存的形态复核留痕前向表现，并支持研究筛选。 */
    public ResponseDTO<QuantPatternManualReviewSummaryVO> summary(Integer limit, String patternType,
            String direction, String reviewConclusion, String reliabilityStatus,
            Integer minimumMatured20, Integer minimumSample, Boolean onlyQualified, Boolean onlyRisk) {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) {
            return ResponseDTO.ok(QuantPatternManualReviewSummaryVO.unavailable("未获取到登录用户，无法读取K线形态跟踪汇总。"));
        }
        int safeLimit = Math.max(1, Math.min(limit == null ? 500 : limit, 2000));
        try {
            return ResponseDTO.ok(summarize(manualReviewDao.selectByEmployee(employeeId, safeLimit),
                    patternType, direction, reviewConclusion, reliabilityStatus,
                    minimumMatured20, minimumSample, onlyQualified, onlyRisk));
        } catch (RuntimeException exception) {
            return ResponseDTO.ok(QuantPatternManualReviewSummaryVO.unavailable(
                    "K线形态复核留痕汇总不可用，请先执行V50和V51 SQL：" + exception.getMessage()));
        }
    }

    static QuantPatternManualReviewEntity buildEntity(Long employeeId, QuantPatternManualReviewSaveForm form) {
        QuantPatternAnalysisVO analysis = form.getAnalysis();
        QuantPatternAnalysisVO.PatternReliability reliability = analysis.getPatternReliability();
        LocalDateTime now = LocalDateTime.now();
        QuantPatternManualReviewEntity entity = new QuantPatternManualReviewEntity();
        entity.setEmployeeId(employeeId);
        entity.setReviewSource("MANUAL");
        entity.setSecurityId(form.getSecurityId());
        entity.setSymbol(form.getSymbol());
        entity.setSecurityName(form.getSecurityName());
        entity.setSecurityType(StringUtils.defaultIfBlank(form.getSecurityType(), "STOCK"));
        entity.setPeriod(StringUtils.defaultIfBlank(form.getPeriod(), "day"));
        entity.setAdjustType(StringUtils.defaultIfBlank(form.getAdjustType(), "forward"));
        entity.setAnalysisDate(form.getAnalysisDate() != null ? form.getAnalysisDate()
                : analysis.getLatestTradeDate() != null ? analysis.getLatestTradeDate() : LocalDate.now());
        entity.setPatternType(StringUtils.defaultIfBlank(analysis.getPatternType(), "UNKNOWN"));
        entity.setPatternName(StringUtils.defaultIfBlank(analysis.getPatternName(), analysis.getPatternType()));
        entity.setDirection(analysis.getDirection());
        entity.setSignalState(StringUtils.defaultIfBlank(analysis.getSignalState(), analysis.getPhase()));
        entity.setConfidence(analysis.getConfidence());
        entity.setReviewConclusion(StringUtils.defaultIfBlank(analysis.getReviewConclusion(), "OBSERVE"));
        entity.setReviewConclusionLabel(StringUtils.defaultIfBlank(analysis.getReviewConclusionLabel(), "继续观察"));
        if (reliability != null) {
            entity.setReliabilityStatus(reliability.getReliabilityStatus());
            entity.setReliabilityLabel(reliability.getReliabilityLabel());
            entity.setReliabilitySampleCount(reliability.getSampleCount());
            entity.setReliabilityHitRatePct(reliability.getHitRatePct());
            entity.setReliabilityAverageReturnPct(reliability.getAverageDirectionReturnPct());
            entity.setReliabilityFalseBreakoutRatePct(reliability.getFalseBreakoutRatePct());
        }
        entity.setRiskRewardRatio(analysis.getRiskRewardRatio());
        entity.setFactorAlignmentStatus(analysis.getFactorAlignmentStatus());
        entity.setFactorScore(analysis.getFactorScore());
        entity.setHigherPeriodStatus(analysis.getHigherPeriodStatus());
        entity.setMarketRegime(analysis.getMarketRegime());
        entity.setReviewNote(buildReviewNote(form, analysis));
        entity.setSnapshotJson(JSON.toJSONString(snapshot(form), SerializerFeature.DisableCircularReferenceDetect));
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        return entity;
    }

    static boolean applyForwardOutcome(QuantPatternManualReviewEntity row, List<QuantDailyQuoteEntity> quotes) {
        if (row == null || row.getAnalysisDate() == null || quotes == null || quotes.isEmpty()) return false;
        quotes.sort(Comparator.comparing(QuantDailyQuoteEntity::getTradeDate));
        int baseIndex = -1;
        for (int index = 0; index < quotes.size(); index++) {
            QuantDailyQuoteEntity quote = quotes.get(index);
            if (quote.getTradeDate() == null || quote.getClosePrice() == null
                    || quote.getClosePrice().compareTo(BigDecimal.ZERO) <= 0) continue;
            if (!quote.getTradeDate().isBefore(row.getAnalysisDate())) {
                baseIndex = index;
                break;
            }
        }
        if (baseIndex < 0) return false;
        BigDecimal baseClose = quotes.get(baseIndex).getClosePrice();
        applyHorizon(row, quotes, baseIndex, baseClose, 5);
        applyHorizon(row, quotes, baseIndex, baseClose, 10);
        applyHorizon(row, quotes, baseIndex, baseClose, 20);
        return true;
    }

    static QuantPatternManualReviewSummaryVO summarize(List<QuantPatternManualReviewEntity> rows) {
        return summarize(rows, null, null, null, null, null, null, false, false);
    }

    static QuantPatternManualReviewSummaryVO summarize(List<QuantPatternManualReviewEntity> rows,
            String patternType, String direction, String reviewConclusion, String reliabilityStatus,
            Integer minimumMatured20, Integer minimumSample, Boolean onlyQualified, Boolean onlyRisk) {
        QuantPatternManualReviewSummaryVO result = new QuantPatternManualReviewSummaryVO();
        List<QuantPatternManualReviewEntity> safeRows = rows == null ? java.util.Collections.emptyList() : rows;
        int minMatured20 = clamp(minimumMatured20 == null ? DEFAULT_MIN_MATURED20 : minimumMatured20, 0, 500);
        int minSample = clamp(minimumSample == null ? DEFAULT_MIN_SAMPLE : minimumSample, 0, 500);
        List<QuantPatternManualReviewEntity> filteredRows = safeRows.stream()
                .filter(row -> matches(row, patternType, direction, reviewConclusion, reliabilityStatus))
                .collect(Collectors.toList());
        result.setSourceCount(safeRows.size());
        result.setFilteredCount(filteredRows.size());
        result.setTotalCount(filteredRows.size());
        Map<String, SummaryAccumulator> grouped = new HashMap<>();
        for (QuantPatternManualReviewEntity row : filteredRows) {
            if (row == null) continue;
            if (Boolean.TRUE.equals(row.getForward5MaturedFlag())) result.setMatured5Count(result.getMatured5Count() + 1);
            if (Boolean.TRUE.equals(row.getForward10MaturedFlag())) result.setMatured10Count(result.getMatured10Count() + 1);
            if (Boolean.TRUE.equals(row.getForward20MaturedFlag())) result.setMatured20Count(result.getMatured20Count() + 1);
            if (!Boolean.TRUE.equals(row.getForward20MaturedFlag())) result.setPendingCount(result.getPendingCount() + 1);
            String key = StringUtils.defaultIfBlank(row.getPatternType(), "UNKNOWN") + "|"
                    + StringUtils.defaultIfBlank(row.getDirection(), "UNKNOWN") + "|"
                    + StringUtils.defaultIfBlank(row.getReviewConclusion(), "OBSERVE");
            grouped.computeIfAbsent(key, ignored -> new SummaryAccumulator(row)).add(row);
        }
        List<QuantPatternManualReviewSummaryVO.PatternGroup> groups = grouped.values().stream()
                .map(accumulator -> accumulator.toVO(minMatured20, minSample))
                .sorted(Comparator.comparing(QuantPatternManualReviewSummaryVO.PatternGroup::getSampleCount).reversed())
                .collect(Collectors.toList());
        if (Boolean.TRUE.equals(onlyQualified)) {
            groups = groups.stream().filter(group -> Boolean.TRUE.equals(group.getQualified())).collect(Collectors.toList());
        }
        if (Boolean.TRUE.equals(onlyRisk)) {
            groups = groups.stream().filter(group -> Boolean.TRUE.equals(group.getRiskFlag())).collect(Collectors.toList());
        }
        result.setGroups(groups);
        result.setQualifiedGroupCount((int) groups.stream()
                .filter(group -> Boolean.TRUE.equals(group.getQualified())).count());
        if (result.getTotalCount() == 0) {
            result.setConclusion("NO_SAMPLE");
            result.setNote("暂无K线形态人工复核留痕，先在K线研判面板点击“留痕跟踪”。");
        } else if (result.getMatured20Count() == 0) {
            result.setConclusion("WAITING_T20");
            result.setNote("已有" + result.getTotalCount() + "条留痕，但暂未形成T+20成熟样本；T+5/T+10仅作阶段观察。");
        } else {
            result.setConclusion("AVAILABLE");
            result.setNote("已形成" + result.getMatured20Count() + "条T+20成熟样本，可按形态、方向和复核结论继续比较。");
        }
        decorateQuality(result, minMatured20);
        return result;
    }

    private static boolean matches(QuantPatternManualReviewEntity row, String patternType,
            String direction, String reviewConclusion, String reliabilityStatus) {
        if (row == null) return false;
        return matchesFilter(row.getPatternType(), patternType)
                && matchesFilter(row.getDirection(), direction)
                && matchesFilter(row.getReviewConclusion(), reviewConclusion)
                && matchesFilter(row.getReliabilityStatus(), reliabilityStatus);
    }

    private static boolean matchesFilter(String actual, String expected) {
        return StringUtils.isBlank(expected) || StringUtils.equalsIgnoreCase(actual, expected.trim());
    }

    private static int clamp(Integer value, int min, int max) {
        return Math.max(min, Math.min(value == null ? min : value, max));
    }

    private static void decorateQuality(QuantPatternManualReviewSummaryVO result, int minMatured20) {
        if (result.getTotalCount() == 0) {
            result.setQualityConclusion("NO_SAMPLE");
            result.setQualityNote("当前筛选条件下没有留痕样本，不能形成质量结论。");
            return;
        }
        if (result.getMatured20Count() == 0) {
            result.setQualityConclusion("WAITING_MATURITY");
            result.setQualityNote("T+20尚未成熟，当前只适合观察T+5/T+10阶段表现。");
            return;
        }
        if (result.getMatured20Count() < minMatured20) {
            result.setQualityConclusion("INSUFFICIENT");
            result.setQualityNote("T+20成熟样本为" + result.getMatured20Count() + "条，低于研究门槛"
                    + minMatured20 + "条，暂不输出有效质量结论。");
            return;
        }
        long qualified = result.getGroups().stream()
                .filter(group -> Boolean.TRUE.equals(group.getQualified())).count();
        long risky = result.getGroups().stream()
                .filter(group -> Boolean.TRUE.equals(group.getRiskFlag())).count();
        long eligible = result.getGroups().stream()
                .filter(group -> !"等待T+20成熟".equals(group.getQualityLabel())
                        && !"样本不足".equals(group.getQualityLabel())).count();
        if (qualified > 0 && risky == 0 && qualified == eligible) {
            result.setQualityConclusion("POSITIVE");
            result.setQualityNote("至少有一个分组达到T+20样本、命中率和方向收益门槛，可作为阶段性正向证据；仍需继续积累样本。");
        } else if (qualified == 0 && risky > 0) {
            result.setQualityConclusion("RISKY");
            result.setQualityNote("达到样本门槛的分组中存在历史风险偏高结果，暂不建议据此强化形态结论。");
        } else {
            result.setQualityConclusion("INSUFFICIENT");
            result.setQualityNote("样本已成熟，但各分组尚未同时满足命中率和方向收益门槛；请结合人工复核继续观察。");
        }
    }

    private static void applyHorizon(QuantPatternManualReviewEntity row, List<QuantDailyQuoteEntity> quotes,
            int baseIndex, BigDecimal baseClose, int horizon) {
        int targetIndex = baseIndex + horizon;
        if (targetIndex >= quotes.size()) {
            setHorizon(row, horizon, null, null, null, false);
            return;
        }
        QuantDailyQuoteEntity target = quotes.get(targetIndex);
        if (target.getClosePrice() == null || target.getClosePrice().compareTo(BigDecimal.ZERO) <= 0) {
            setHorizon(row, horizon, target.getTradeDate(), null, null, false);
            return;
        }
        BigDecimal returnPct = target.getClosePrice()
                .divide(baseClose, 8, RoundingMode.HALF_UP)
                .subtract(BigDecimal.ONE)
                .multiply(new BigDecimal("100"))
                .setScale(4, RoundingMode.HALF_UP);
        BigDecimal directionReturnPct = "BEARISH".equals(row.getDirection())
                ? returnPct.negate() : returnPct;
        setHorizon(row, horizon, target.getTradeDate(), returnPct, directionReturnPct, true);
    }

    private static void setHorizon(QuantPatternManualReviewEntity row, int horizon, LocalDate date,
            BigDecimal returnPct, BigDecimal directionReturnPct, boolean matured) {
        if (horizon == 5) {
            row.setForward5Date(date);
            row.setForward5ReturnPct(returnPct);
            row.setForward5DirectionReturnPct(directionReturnPct);
            row.setForward5MaturedFlag(matured);
        } else if (horizon == 10) {
            row.setForward10Date(date);
            row.setForward10ReturnPct(returnPct);
            row.setForward10DirectionReturnPct(directionReturnPct);
            row.setForward10MaturedFlag(matured);
        } else {
            row.setForward20Date(date);
            row.setForward20ReturnPct(returnPct);
            row.setForward20DirectionReturnPct(directionReturnPct);
            row.setForward20MaturedFlag(matured);
        }
    }

    private static void appendNote(QuantPatternManualReviewBackfillVO result, String note) {
        if (result.getNotes().size() < 5) result.getNotes().add(note);
    }

    private static class SummaryAccumulator {
        private final String patternType;
        private final String patternName;
        private final String direction;
        private final String reviewConclusion;
        private final String reliabilityStatus;
        private final String reliabilityLabel;
        private int sampleCount;
        private int matured5Count;
        private int hit5Count;
        private BigDecimal return5Sum = BigDecimal.ZERO;
        private int matured10Count;
        private int hit10Count;
        private BigDecimal return10Sum = BigDecimal.ZERO;
        private int matured20Count;
        private int hit20Count;
        private BigDecimal return20Sum = BigDecimal.ZERO;

        private SummaryAccumulator(QuantPatternManualReviewEntity seed) {
            this.patternType = StringUtils.defaultIfBlank(seed.getPatternType(), "UNKNOWN");
            this.patternName = seed.getPatternName();
            this.direction = StringUtils.defaultIfBlank(seed.getDirection(), "UNKNOWN");
            this.reviewConclusion = StringUtils.defaultIfBlank(seed.getReviewConclusion(), "OBSERVE");
            this.reliabilityStatus = StringUtils.defaultIfBlank(seed.getReliabilityStatus(), "UNKNOWN");
            this.reliabilityLabel = seed.getReliabilityLabel();
        }

        private void add(QuantPatternManualReviewEntity row) {
            sampleCount++;
            if (Boolean.TRUE.equals(row.getForward5MaturedFlag()) && row.getForward5DirectionReturnPct() != null) {
                matured5Count++;
                return5Sum = return5Sum.add(row.getForward5DirectionReturnPct());
                if (row.getForward5DirectionReturnPct().compareTo(BigDecimal.ZERO) > 0) hit5Count++;
            }
            if (Boolean.TRUE.equals(row.getForward10MaturedFlag()) && row.getForward10DirectionReturnPct() != null) {
                matured10Count++;
                return10Sum = return10Sum.add(row.getForward10DirectionReturnPct());
                if (row.getForward10DirectionReturnPct().compareTo(BigDecimal.ZERO) > 0) hit10Count++;
            }
            if (Boolean.TRUE.equals(row.getForward20MaturedFlag()) && row.getForward20DirectionReturnPct() != null) {
                matured20Count++;
                return20Sum = return20Sum.add(row.getForward20DirectionReturnPct());
                if (row.getForward20DirectionReturnPct().compareTo(BigDecimal.ZERO) > 0) hit20Count++;
            }
        }

        private QuantPatternManualReviewSummaryVO.PatternGroup toVO(int minMatured20, int minSample) {
            QuantPatternManualReviewSummaryVO.PatternGroup vo = new QuantPatternManualReviewSummaryVO.PatternGroup();
            vo.setPatternType(patternType);
            vo.setPatternName(patternName);
            vo.setDirection(direction);
            vo.setReviewConclusion(reviewConclusion);
            vo.setReliabilityStatus(reliabilityStatus);
            vo.setReliabilityLabel(reliabilityLabel);
            vo.setSampleCount(sampleCount);
            vo.setMatured5Count(matured5Count);
            vo.setHitRate5Pct(rate(hit5Count, matured5Count));
            vo.setAverageDirectionReturn5Pct(average(return5Sum, matured5Count));
            vo.setMatured10Count(matured10Count);
            vo.setHitRate10Pct(rate(hit10Count, matured10Count));
            vo.setAverageDirectionReturn10Pct(average(return10Sum, matured10Count));
            vo.setMatured20Count(matured20Count);
            vo.setHitRate20Pct(rate(hit20Count, matured20Count));
            vo.setAverageDirectionReturn20Pct(average(return20Sum, matured20Count));
            decorateGroupQuality(vo, minMatured20, minSample);
            return vo;
        }

        private void decorateGroupQuality(QuantPatternManualReviewSummaryVO.PatternGroup vo,
                int minMatured20, int minSample) {
            if (sampleCount < minSample || matured20Count < minMatured20) {
                vo.setQualityLabel(matured20Count == 0 ? "等待T+20成熟" : "样本不足");
                vo.setQualityNote("样本" + sampleCount + "条，T+20成熟" + matured20Count
                        + "条；门槛为样本" + minSample + "条、T+20成熟" + minMatured20 + "条。");
                return;
            }
            if (vo.getHitRate20Pct() != null && vo.getAverageDirectionReturn20Pct() != null
                    && vo.getAverageDirectionReturn20Pct().compareTo(BigDecimal.ZERO) > 0
                    && vo.getHitRate20Pct().compareTo(POSITIVE_HIT_RATE_THRESHOLD) >= 0) {
                vo.setQualified(true);
                vo.setQualityLabel("阶段性正向");
                vo.setQualityNote("T+20命中率" + vo.getHitRate20Pct() + "%，平均方向收益"
                        + vo.getAverageDirectionReturn20Pct() + "%，达到当前研究门槛。");
                return;
            }
            if (vo.getHitRate20Pct() != null && vo.getAverageDirectionReturn20Pct() != null
                    && (vo.getAverageDirectionReturn20Pct().compareTo(BigDecimal.ZERO) < 0
                    || vo.getHitRate20Pct().compareTo(RISK_HIT_RATE_THRESHOLD) < 0)) {
                vo.setRiskFlag(true);
                vo.setQualityLabel("历史风险偏高");
                vo.setQualityNote("T+20命中率" + vo.getHitRate20Pct() + "%，平均方向收益"
                        + vo.getAverageDirectionReturn20Pct() + "%，未达到当前研究门槛。");
                return;
            }
            vo.setQualityLabel("证据尚不明确");
            vo.setQualityNote("样本已成熟，但命中率与方向收益未形成一致结论。");
        }

        private BigDecimal rate(int hit, int total) {
            if (total <= 0) return null;
            return BigDecimal.valueOf(hit * 100D / total).setScale(4, RoundingMode.HALF_UP);
        }

        private BigDecimal average(BigDecimal sum, int total) {
            if (total <= 0) return null;
            return sum.divide(BigDecimal.valueOf(total), 4, RoundingMode.HALF_UP);
        }
    }

    private static String buildReviewNote(QuantPatternManualReviewSaveForm form, QuantPatternAnalysisVO analysis) {
        String action = StringUtils.defaultIfBlank(form.getReviewAction(), "TRACK");
        String prefix = "TRACK".equals(action) ? "留痕跟踪" : "WATCH".equals(action) ? "继续观察" : "暂不跟踪";
        String note = StringUtils.defaultString(form.getReviewNote());
        String summary = StringUtils.defaultString(analysis.getSummary());
        return StringUtils.abbreviate(prefix + (StringUtils.isBlank(note) ? "" : "：" + note)
                + (StringUtils.isBlank(summary) ? "" : "；" + summary), 1000);
    }

    private static Map<String, Object> snapshot(QuantPatternManualReviewSaveForm form) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("securityId", form.getSecurityId());
        map.put("symbol", form.getSymbol());
        map.put("securityName", form.getSecurityName());
        map.put("securityType", form.getSecurityType());
        map.put("period", form.getPeriod());
        map.put("adjustType", form.getAdjustType());
        map.put("analysisDate", form.getAnalysisDate());
        map.put("reviewAction", form.getReviewAction());
        map.put("reviewNote", form.getReviewNote());
        map.put("analysis", form.getAnalysis());
        return map;
    }

    private static QuantPatternManualReviewVO toVO(QuantPatternManualReviewEntity entity) {
        QuantPatternManualReviewVO vo = new QuantPatternManualReviewVO();
        vo.setStorageAvailable(true);
        vo.setReviewId(entity.getReviewId());
        vo.setAnalysisDate(entity.getAnalysisDate());
        vo.setReviewConclusion(entity.getReviewConclusion());
        vo.setReviewConclusionLabel(entity.getReviewConclusionLabel());
        vo.setReliabilityStatus(entity.getReliabilityStatus());
        vo.setReliabilityLabel(entity.getReliabilityLabel());
        vo.setUpdateTime(entity.getUpdateTime());
        return vo;
    }
}
